package com.handmade.gomoku;

import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 同一局域网下的一对一对局：
 *   房主：监听 32200 等一个人连进来，同时用 UDP 应答「发现」广播；
 *   加入方：先发广播找人，没找到再扫一遍本网段（有些路由器挡广播）。
 * 消息是「长度前缀 + JSON」，一次一条，不需要处理粘包。
 * 房主执黑先下，加入方执白。
 */
public class Lan {

    public static final int PORT = 32200;
    private static final int DISC_PORT = 32201;
    private static final String ASK = "GOMOKU?";
    private static final String ANS = "GOMOKU!";

    public interface Listener {
        /** 握手完成，可以开始下棋了 */
        void onPeer(String peerName);

        /**
         * 对方发来整盘状态（每一次落子、跳过、认输、开新局都发一次整盘）。
         * 只认整盘、不认单步，丢一条消息也不会两边越走越歪。
         */
        void onState(String data, int seq);

        /** 对方离开或连接断开 */
        void onGone(String why);
    }

    private volatile boolean closed;
    private volatile boolean discovering;
    private ServerSocket server;
    private Socket sock;
    private DataInputStream in;
    private DataOutputStream out;
    private DatagramSocket discoSock;
    private String roomName = "五子棋房间";
    private Listener listener;

    /** 房间号：一台设备有 Wi-Fi 和 10.x 两块网卡时，同一个房间会被搜到两次，靠它去重 */
    public final String roomId = Integer.toHexString((int) (Math.random() * 0xFFFFFF) + 0x100000);

    /** 正常版禁止同一台手机分屏自己跟自己下；自战版才打开 */
    public boolean allowSameDevice = true;

    /** 最近一次发出的整盘状态 + 对方确认到第几号，没确认就重发 */
    private volatile String lastData;
    private volatile int lastSeq;
    private volatile int ackedSeq;
    private boolean resenderOn;

    public void setRoomName(String name) {
        if (name != null && name.length() > 0) roomName = name;
    }

    // ---------------- 房主 ----------------

    public void host(Listener l) {
        listener = l;
        closed = false;
        new Thread(() -> {
            try {
                server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(PORT));
                startDiscoveryAnswer();
                // 一直等，直到有人握手成功；扫描端口的探测连接会连上又立刻断开，这里要能容错
                while (!closed) {
                    Socket s = server.accept();
                    try {
                        attach(s);
                        // 扫端口会连上又什么都不发，握手必须设超时，否则房主会被一个探测连接卡死
                        s.setSoTimeout(2500);
                        JSONObject first = new JSONObject(in.readUTF());
                        String kind = first.optString("t");
                        if ("probe".equals(kind)) {
                            // 别人在搜房间：只回一句"我在这"，绝不占房主的位置
                            sendMsg(new JSONObject().put("t", "pong").put("name", roomName).put("id", roomId));
                        } else if ("join".equals(kind)) {
                            String peer = first.optString("name", "对方");
                            String remote = s.getInetAddress() == null
                                    ? "" : s.getInetAddress().getHostAddress();
                            if (!allowSameDevice && isSelf(remote)) {
                                // 同一台手机分屏自己连自己：正常版直接拒绝
                                sendMsg(new JSONObject().put("t", "refuse")
                                        .put("why", "同一台手机不能自己跟自己下，请用两台设备"));
                                closeQuietly(s);
                                detach();
                                continue;
                            }
                            sendMsg(new JSONObject().put("t", "welcome").put("name", roomName));
                            s.setSoTimeout(0);   // 对局期间回到阻塞读
                            stopDiscoveryAnswer();
                            closeServer();
                            startResender();
                            listener.onPeer(peer);
                            readLoop();
                            return;
                        }
                    } catch (Exception bad) {
                        // 不是我们认识的东西，关掉继续等
                    }
                    closeQuietly(s);
                    detach();
                }
            } catch (Throwable t) {
                if (!closed) listener.onGone("开房间失败：" + brief(t));
            }
        }, "gomoku-host").start();
    }

    // ---------------- 加入 ----------------

    public void join(String ip, Listener l) {
        listener = l;
        closed = false;
        new Thread(() -> {
            try {
                if (!allowSameDevice && isSelf(ip)) {
                    listener.onGone("同一台手机不能自己跟自己下，请用两台设备");
                    return;
                }
                Socket s = new Socket();
                s.connect(new InetSocketAddress(ip, PORT), 3500);
                attach(s);
                s.setSoTimeout(5000);   // 等房主应答，不能无限等
                sendMsg(new JSONObject().put("t", "join").put("name", roomName));
                JSONObject welcome = new JSONObject(in.readUTF());
                if (!"welcome".equals(welcome.optString("t"))) throw new IOException("房主没有应答");
                s.setSoTimeout(0);
                startResender();
                listener.onPeer(welcome.optString("name", "房主"));
                readLoop();
            } catch (Throwable t) {
                if (!closed) listener.onGone("连不上：" + brief(t));
            }
        }, "gomoku-join").start();
    }

    private void readLoop() {
        try {
            while (!closed) {
                JSONObject j = new JSONObject(in.readUTF());
                String t = j.optString("t");
                if ("state".equals(t)) {
                    listener.onState(j.optString("d", ""), j.optInt("n", 0));
                } else if ("ack".equals(t)) {
                    ackedSeq = j.optInt("n", 0);   // 对方收到了，不用再重发
                } else if ("refuse".equals(t)) {
                    listener.onGone(j.optString("why", "对方拒绝了连接"));
                    return;
                } else if ("bye".equals(t)) {
                    listener.onGone("对方离开了房间");
                    return;
                }
            }
        } catch (Throwable t) {
            if (!closed) listener.onGone("连接已断开");
        }
    }

    // ---------------- 发送 ----------------

    /** 发整盘状态：data 见 Game.encode()，seq 是第几次变更，用来丢弃重复包 */
    public void sendState(String data, int seq) {
        lastData = data;
        lastSeq = seq;
        trySendState();
    }

    /** 收到并应用了对方的整盘，回一句"收到第几号"，对方就不再重发 */
    public void sendAck(int seq) {
        try {
            sendMsg(new JSONObject().put("t", "ack").put("n", seq));
        } catch (Throwable ignored) {
        }
    }

    private void trySendState() {
        if (lastData == null) return;
        try {
            sendMsg(new JSONObject().put("t", "state")
                    .put("d", lastData).put("n", lastSeq));
        } catch (Throwable ignored) {
            // 这条没发出去不要紧，下面每秒重发一次，直到对方 ack
        }
    }

    /** 每 1 秒看一眼：对方没确认就重发上一盘。丢包、卡顿都能自己补回来 */
    private void startResender() {
        if (resenderOn) return;
        resenderOn = true;
        Thread t = new Thread(() -> {
            while (!closed) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
                if (lastData != null && lastSeq > ackedSeq && out != null) trySendState();
            }
        }, "gomoku-resend");
        t.setDaemon(true);
        t.start();
    }

    public void sendBye() {
        try {
            sendMsg(new JSONObject().put("t", "bye"));
        } catch (Throwable ignored) {
        }
    }

    private synchronized void sendMsg(JSONObject o) throws IOException {
        if (out == null) throw new IOException("还没连上");
        out.writeUTF(o.toString());
        out.flush();
    }

    private synchronized void attach(Socket s) throws IOException {
        sock = s;
        s.setTcpNoDelay(true);
        in = new DataInputStream(s.getInputStream());
        out = new DataOutputStream(s.getOutputStream());
    }

    private synchronized void detach() {
        in = null;
        out = null;
    }

    public void close() {
        closed = true;
        stopDiscoveryAnswer();
        closeServer();
        closeQuietly(sock);
        sock = null;
        detach();
    }

    // ---------------- 自动发现 ----------------

    /** 房主：收到 "GOMOKU?" 就回一句带房间名的 "GOMOKU!名字" */
    private void startDiscoveryAnswer() {
        try {
            discoSock = new DatagramSocket(null);
            discoSock.setReuseAddress(true);
            discoSock.bind(new InetSocketAddress(DISC_PORT));
        } catch (Throwable t) {
            discoSock = null;   // 端口被别的房主占了就只支持手填 IP，不影响对局
            return;
        }
        Thread th = new Thread(() -> {
            byte[] buf = new byte[256];
            while (!closed && discoSock != null && !discoSock.isClosed()) {
                try {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    discoSock.receive(pkt);
                    String q = new String(pkt.getData(), 0, pkt.getLength(), "UTF-8");
                    if (q.startsWith(ASK)) {
                        byte[] ans = (ANS + roomId + "|" + roomName).getBytes("UTF-8");
                        discoSock.send(new DatagramPacket(ans, ans.length, pkt.getAddress(), pkt.getPort()));
                    }
                } catch (Throwable ignored) {
                    // socket 被关掉时会抛，正常退出
                }
            }
        }, "gomoku-disco");
        th.setDaemon(true);
        th.start();
    }

    private void stopDiscoveryAnswer() {
        try {
            if (discoSock != null) discoSock.close();
        } catch (Throwable ignored) {
        }
        discoSock = null;
    }

    /**
     * 加入方：广播找人，1.6 秒没回应就把本网段 254 个地址快速探一遍
     * （很多路由器/公司网络会挡广播，只靠 UDP 会一台都搜不到）。
     * 同一个房间可能从几块网卡回好几条（192.168.x 和 10.x 都回），按房间号去重，只留一条。
     */
    public void discover(long timeoutMs, Consumer<List<String[]>> cb) {
        discovering = true;
        new Thread(() -> {
            Map<String, String[]> byId = new LinkedHashMap<>();
            String myIp = localIp();

            udpAsk(myIp, byId, timeoutMs);

            if (byId.isEmpty() && discovering && myIp != null) {
                scanSubnet(myIp, byId);
            }
            List<String[]> found = new ArrayList<>(byId.values());
            // 自己网段那条排前面（10.x 这种多半是运营商/VPN 网卡，优先用能直连的那个）
            try {
                found.sort((a, b) -> {
                    boolean sa = sameSubnet(a[0], myIp), sb = sameSubnet(b[0], myIp);
                    if (sa != sb) return sa ? -1 : 1;
                    return Integer.compare(ipTail(a[0]), ipTail(b[0]));
                });
            } catch (Throwable ignored) {
            }
            discovering = false;
            if (cb != null) cb.accept(found);
        }, "gomoku-discover").start();
    }

    private void putRoom(Map<String, String[]> byId, String id, String ip, String name) {
        synchronized (byId) {
            String[] old = byId.get(id);
            String label = name == null || name.isEmpty() ? "五子棋房间" : name;
            String myIp = localIp();
            if (old == null) {
                if (byId.size() < 12) byId.put(id, new String[]{ip, label});
            } else if (sameSubnet(ip, myIp) && !sameSubnet(old[0], myIp)) {
                byId.put(id, new String[]{ip, label});   // 换成能直连的那个地址
            }
        }
    }

    private void udpAsk(String myIp, Map<String, String[]> byId, long timeoutMs) {
        DatagramSocket ds = null;
        try {
            ds = new DatagramSocket();
            ds.setBroadcast(true);
            byte[] ask = ASK.getBytes("UTF-8");
            Set<String> targets = new HashSet<>();
            targets.add("255.255.255.255");
            if (myIp != null) {
                int dot = myIp.lastIndexOf('.');
                if (dot > 0) targets.add(myIp.substring(0, dot + 1) + "255");
            }
            for (String host : targets) {
                try {
                    ds.send(new DatagramPacket(ask, ask.length,
                            InetAddress.getByName(host), DISC_PORT));
                } catch (Throwable ignored) {
                }
            }
            ds.setSoTimeout(120);
            long end = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[256];
            while (discovering && System.currentTimeMillis() < end) {
                try {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    ds.receive(pkt);
                    String s = new String(pkt.getData(), 0, pkt.getLength(), "UTF-8");
                    if (!s.startsWith(ANS)) continue;
                    String body = s.substring(ANS.length()).trim();
                    String id, name;
                    int bar = body.indexOf('|');
                    if (bar >= 0) {
                        id = body.substring(0, bar);
                        name = body.substring(bar + 1).trim();
                    } else {
                        id = body;          // 老格式没有房间号，就用名字顶
                        name = body;
                    }
                    putRoom(byId, id, pkt.getAddress().getHostAddress(), name);
                } catch (Throwable ignored) {
                    // 超时就继续等，直到 end
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (ds != null) ds.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void scanSubnet(String myIp, Map<String, String[]> byId) {
        int dot = myIp.lastIndexOf('.');
        if (dot <= 0) return;
        final String prefix = myIp.substring(0, dot + 1);
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch latch = new CountDownLatch(254);
        for (int i = 1; i <= 254; i++) {
            final String ip = prefix + i;
            if (ip.equals(myIp) || !discovering) {
                latch.countDown();
                continue;
            }
            pool.execute(() -> {
                Socket s = null;
                try {
                    s = new Socket();
                    s.connect(new InetSocketAddress(ip, PORT), 300);
                    // 只"连得上"不能算房间：路由器/代理会替任何地址应答 SYN，
                    // 必须真问一句 probe 并等到对端回 pong 才算找到。
                    s.setSoTimeout(800);
                    DataInputStream sin = new DataInputStream(s.getInputStream());
                    DataOutputStream sout = new DataOutputStream(s.getOutputStream());
                    sout.writeUTF(new JSONObject().put("t", "probe").toString());
                    sout.flush();
                    JSONObject r = new JSONObject(sin.readUTF());
                    if (!"pong".equals(r.optString("t"))) return;
                    String id = r.optString("id", ip);
                    putRoom(byId, id, ip, r.optString("name", "").trim());
                } catch (Throwable ignored) {
                } finally {
                    closeQuietly(s);
                    latch.countDown();
                }
            });
        }
        try {
            latch.await(6, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
        pool.shutdownNow();
    }

    /** 停止搜索（关掉加入面板时调用） */
    public void stopDiscover() {
        discovering = false;
    }

    // ---------------- 工具 ----------------

    /** 是不是本机自己的地址（分屏自己连自己时两边 IP 一样） */
    private static boolean isSelf(String ip) {
        if (ip == null || ip.isEmpty()) return false;
        String mine = localIp();
        if (mine == null) return false;
        if (ip.equals(mine)) return true;
        return ip.equals("127.0.0.1") || ip.startsWith("127.");
    }

    /** 本机在局域网里的 IPv4：优先 192.168（家用路由器），其次 172.16–31，最后才用 10.x */
    public static String localIp() {
        String best = null;
        int bestRank = 99;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    int rank;
                    if (ip.startsWith("192.168.")) rank = 0;
                    else if (ip.startsWith("172.")) rank = 1;
                    else rank = 2;             // 10.x 往往是 VPN / 运营商网卡
                    if (rank < bestRank) {
                        bestRank = rank;
                        best = ip;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return best;
    }

    /** 两个地址是不是同一个网段（前三个数字一样） */
    private static boolean sameSubnet(String ip, String myIp) {
        if (ip == null || myIp == null) return false;
        int a = ip.lastIndexOf('.');
        int b = myIp.lastIndexOf('.');
        return a > 0 && b > 0 && ip.substring(0, a).equals(myIp.substring(0, b));
    }

    private static int ipTail(String ip) {
        try {
            String[] p = ip.split("\\.");
            return p.length == 4 ? Integer.parseInt(p[3]) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        try {
            if (c != null) c.close();
        } catch (Throwable ignored) {
        }
    }

    private void closeServer() {
        try {
            if (server != null) server.close();
        } catch (Throwable ignored) {
        }
        server = null;
    }

    private static String brief(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.isEmpty()) return t.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) + "…" : m;
    }
}