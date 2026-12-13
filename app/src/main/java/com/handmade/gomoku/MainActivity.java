package com.handmade.gomoku;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {

    private FrameLayout root;
    private View homeScreen;
    private View gameScreen;

    private BoardView board;
    private TextView statusText;
    private TextView peerText;
    private TextView restartBtn;
    private TextView resignBtn;

    private final Game game = new Game();
    private final Handler ui = new Handler(Looper.getMainLooper());

    /** 联机状态 */
    private Lan lan;
    private Lan discoverer;
    private boolean online;
    private int myColor = Game.BLACK;
    private String peerName = "";
    private boolean resultShown;
    /** 整盘状态的变更序号，两边共用，用来丢弃重复包 */
    private int seq;

    private Dialog sheet;
    private TextView sheetMsg;

    /** 每一手限时 60 秒，超时这一方就跳过，换对方下 */
    private static final long LIMIT_MS = 60_000L;
    private long deadline;
    private boolean tickerOn;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!tickerOn) return;
            if (gameScreen.getVisibility() != View.VISIBLE) {
                tickerOn = false;
                return;
            }
            if (game.over) {
                refresh();
                tickerOn = false;   // 这局结束了，不用再数
                return;
            }
            if (!game.over && deadline > 0 && System.currentTimeMillis() >= deadline) {
                onTimeUp();
            } else {
                refresh();
            }
            ui.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new ColorDrawable(0xFF0B1220));

        root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0B1220, 0xFF141E30});
        root.setBackground(bg);
        setContentView(root);

        homeScreen = buildHome();
        gameScreen = buildGame();
        root.addView(homeScreen, match());
        root.addView(gameScreen, match());
        gameScreen.setVisibility(View.GONE);
    }

    // ---------------- 大厅 ----------------

    private View buildHome() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(46), dp(22), dp(28));

        TextView title = new TextView(this);
        title.setText("五子棋");
        title.setTextColor(0xFFE2E8F0);
        ts(title, 30);
        title.setTypeface(null, Typeface.BOLD);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("v" + versionName()
                + (BuildConfig.UI_SCALE > 1.01f ? " · 大字版" : "")
                + " · 同一 Wi-Fi 下两人对局");
        sub.setTextColor(0xFF6F86A6);
        ts(sub, 12);
        sub.setPadding(0, dp(6), 0, dp(24));
        box.addView(sub);

        box.addView(card("本机对战", "两个人一台手机，轮流点棋盘", v -> startLocal()));
        box.addView(card("创建房间", "这台手机当房主，等对方连进来（执黑先下）", v -> createRoom()));
        box.addView(card("加入房间", "自动搜索同一 Wi-Fi 下的房间，也可手填 IP", v -> openJoinSheet()));

        TextView tip = new TextView(this);
        tip.setText("玩法说明\n"
                + "· 连成五个或更多即胜；225 个点全部下满、谁也没连成五个，算和棋\n"
                + "· 每一手限时 60 秒，超时这一手作废，直接换对方下（棋盘不动）\n"
                + (BuildConfig.ALLOW_SELF_PLAY
                    ? "· 自战版：允许同一台手机分屏自己跟自己下\n"
                    : "· 本版禁止同一台手机分屏自己跟自己下，请用两台设备\n")
                + "· 两台手机必须连同一个 Wi-Fi / 同一个路由器\n"
                + "· 创建房间后把屏幕上显示的 IP 告诉对方，或让对方直接搜索\n"
                + "· 如果搜不到，让对方手填你的 IP\n\n"
                + "跨网络（不同 Wi-Fi、用移动流量）需要一台公网服务器负责中转，"
                + "本版没有做，只做局域网。");
        tip.setTextColor(0xFF5E7290);
        ts(tip, 11);
        tip.setLineSpacing(dp(4), 1f);
        tip.setPadding(dp(2), dp(14), 0, 0);
        box.addView(tip);

        sv.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private View card(String title, String desc, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF141E30);
        g.setCornerRadius(dp(18));
        g.setStroke(dp(1), 0xFF1E2C42);
        c.setBackground(g);
        c.setClickable(true);
        c.setOnClickListener(click);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xFFE2E8F0);
        ts(t, 17);
        t.setTypeface(null, Typeface.BOLD);
        c.addView(t);

        TextView s = new TextView(this);
        s.setText(desc);
        s.setTextColor(0xFF6F86A6);
        ts(s, 12);
        s.setPadding(0, dp(6), 0, 0);
        c.addView(s);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    // ---------------- 棋盘页 ----------------

    private View buildGame() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(24), dp(14), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹ 大厅");
        back.setTextColor(0xFF8FA3BF);
        ts(back, 14);
        back.setPadding(0, dp(6), dp(16), dp(6));
        back.setOnClickListener(v -> {
            closeSheet();
            backHome();
        });
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("五子棋");
        title.setTextColor(0xFFE2E8F0);
        ts(title, 17);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title);
        box.addView(top);

        statusText = new TextView(this);
        ts(statusText, 13);
        statusText.setTypeface(null, Typeface.BOLD);
        statusText.setTextColor(0xFF22D3EE);
        statusText.setPadding(dp(2), dp(12), 0, dp(2));
        box.addView(statusText);

        peerText = new TextView(this);
        ts(peerText, 11);
        peerText.setTextColor(0xFF6F86A6);
        peerText.setPadding(dp(2), 0, 0, dp(6));
        peerText.setVisibility(View.GONE);
        box.addView(peerText);

        board = new BoardView(this);
        board.setGame(game);
        board.setTapListener((x, y) -> tap(x, y));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        blp.topMargin = dp(6);
        box.addView(board, blp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);

        restartBtn = ghostButton("重新开始");
        restartBtn.setOnClickListener(v -> {
            if (online) {
                toast("联机时请用「认输」或等这局结束");
                return;
            }
            resetGame();
            toast("棋盘已清空，黑棋先下");
        });
        row.addView(restartBtn, weight());

        resignBtn = ghostButton("认输");
        resignBtn.setOnClickListener(v -> {
            if (game.over) return;
            // 谁认输：联机时就是我，单机时是当前该下的那方；胜方是另一个人
            int loser = online ? myColor : game.turn;
            game.over = true;
            game.endReason = Game.END_RESIGN;
            game.winner = loser == Game.BLACK ? Game.WHITE : Game.BLACK;
            stopClock();
            pushState();          // 认输也走整盘同步，对方直接看到结果
            board.invalidate();
            refresh();
            showResult();
        });
        row.addView(resignBtn, weight());

        TextView leave = ghostButton("离开");
        leave.setOnClickListener(v -> {
            closeSheet();
            backHome();
        });
        row.addView(leave, weight());

        box.addView(row);
        return box;
    }

    private TextView ghostButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        ts(b, 14);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(0xFFB8C6DA);
        b.setPadding(0, dp(12), 0, dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF16233A);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1), 0xFF22334D);
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        return lp;
    }

    // ---------------- 模式 ----------------

    private void startLocal() {
        online = false;
        myColor = Game.BLACK;
        peerName = "";
        seq = 0;
        peerText.setVisibility(View.GONE);
        restartBtn.setVisibility(View.VISIBLE);
        resignBtn.setVisibility(View.GONE);
        resetGame();
        showGame();
    }

    private void createRoom() {
        online = true;
        myColor = Game.BLACK;
        peerName = "";
        seq = 0;
        lan = new Lan();
        lan.setRoomName(roomLabel());
        lan.allowSameDevice = BuildConfig.ALLOW_SELF_PLAY;

        String ip = Lan.localIp();
        String tip = ip == null
                ? "没读到本机 IP：先确认手机连着 Wi-Fi，再让对方手填试试"
                : "对方在同一 Wi-Fi 下点「加入房间」就能搜到；\n搜不到就手填这个 IP：" + ip;
        waitSheet("房间已开\n\n" + tip + "\n\n等待对方连接…");
        lan.host(new UiListener());
    }

    private void openJoinSheet() {
        final Dialog d = newSheet();
        LinearLayout card = sheetCard();

        TextView title = new TextView(this);
        title.setText("加入房间");
        title.setTextColor(0xFFE2E8F0);
        ts(title, 17);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        final TextView hint = new TextView(this);
        hint.setText("正在同一 Wi-Fi 下搜索…");
        hint.setTextColor(0xFF6F86A6);
        ts(hint, 12);
        hint.setPadding(0, dp(8), 0, dp(10));
        card.addView(hint);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        // 房间多了不能把弹层撑出屏幕，给列表一个限高，里面滚动
        final ScrollView listBox = new ScrollView(this);
        listBox.setVerticalScrollBarEnabled(true);
        LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        card.addView(listBox, lbp);
        listBox.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText ipInput = new EditText(this);
        ipInput.setHint("手填 IP，例如 192.168.1.10");
        ts(ipInput, 14);
        ipInput.setTextColor(0xFFE2E8F0);
        ipInput.setHintTextColor(0xFF566A85);
        ipInput.setInputType(InputType.TYPE_CLASS_TEXT);
        ipInput.setSingleLine(true);
        GradientDrawable ig = new GradientDrawable();
        ig.setColor(0xFF101B2C);
        ig.setCornerRadius(dp(12));
        ig.setStroke(dp(1), 0xFF22334D);
        ipInput.setBackground(ig);
        ipInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = dp(10);
        card.addView(ipInput, ilp);

        TextView connect = new TextView(this);
        connect.setText("连接这个 IP");
        ts(connect, 14);
        connect.setTypeface(null, Typeface.BOLD);
        connect.setGravity(Gravity.CENTER);
        connect.setTextColor(0xFF0B1220);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0xFF22D3EE);
        cg.setCornerRadius(dp(14));
        connect.setBackground(cg);
        connect.setPadding(0, dp(12), 0, dp(12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(12);
        card.addView(connect, clp);
        connect.setOnClickListener(v -> {
            String ip = ipInput.getText().toString().trim();
            if (ip.isEmpty()) {
                toast("上面还没填 IP；能搜到就直接点列表里的房间");
                return;
            }
            d.dismiss();
            joinAt(ip);
        });

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        ts(cancel, 13);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(0xFF6F86A6);
        cancel.setPadding(0, dp(14), 0, dp(4));
        cancel.setOnClickListener(v -> d.dismiss());
        card.addView(cancel);

        d.setOnDismissListener(x -> {
            if (discoverer != null) {
                discoverer.stopDiscover();
                discoverer = null;
            }
        });

        d.setContentView(wrapSheet(card));
        showSheetWindow(d);

        // 搜索放后台，找到几个列几个
        discoverer = new Lan();
        discoverer.discover(1600, rooms -> ui.post(() -> {
            if (isFinishing() || !d.isShowing()) return;
            list.removeAllViews();
            if (rooms == null || rooms.isEmpty()) {
                hint.setText("没搜到房间。确认两边同一个 Wi-Fi，或让对方把 IP 念给你手填。");
                return;
            }
            // 顺序由 Lan 那边定好了（同网段优先），这里不再重排
            hint.setText("找到 " + rooms.size() + " 个，点一下直接进：");
            for (final String[] r : rooms) {
                list.addView(roomRow(r[0], r[1], () -> {
                    d.dismiss();
                    joinAt(r[0]);
                }));
            }
            int h = Math.min(rooms.size(), 4) * dp(78);
            ViewGroup.LayoutParams lp = listBox.getLayoutParams();
            lp.height = h;
            listBox.setLayoutParams(lp);
        }));
    }

    private View roomRow(String ip, String name, final Runnable onPick) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF101B2C);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), 0xFF22334D);
        r.setBackground(g);
        r.setClickable(true);
        r.setOnClickListener(v -> onPick.run());

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        boolean self = !BuildConfig.ALLOW_SELF_PLAY && ip != null && ip.equals(Lan.localIp());
        n.setText(self ? name + "（本机）" : name);
        n.setTextColor(0xFFE2E8F0);
        ts(n, 14);
        TextView p = new TextView(this);
        p.setText(ip);
        p.setTextColor(0xFF6F86A6);
        ts(p, 11);
        p.setPadding(0, dp(3), 0, 0);
        col.addView(n);
        col.addView(p);
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView go = new TextView(this);
        go.setText("加入");
        go.setTextColor(0xFF22D3EE);
        ts(go, 13);
        r.addView(go);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);
        return r;
    }

    private void joinAt(String ip) {
        closeSheet();
        if (!BuildConfig.ALLOW_SELF_PLAY && ip != null && ip.equals(Lan.localIp())) {
            toast("这是本机自己，不能对自己下；请用两台设备");
            return;
        }
        online = true;
        myColor = Game.WHITE;
        peerName = "";
        seq = 0;
        lan = new Lan();
        lan.setRoomName(roomLabel());
        lan.allowSameDevice = BuildConfig.ALLOW_SELF_PLAY;
        waitSheet("正在连接 " + ip + " …");
        lan.join(ip, new UiListener());
    }

    // ---------------- 对局 ----------------

    private void resetGame() {
        game.reset();
        resultShown = false;
        closeSheet();
        restartClock();
        board.invalidate();
        refresh();
    }

    /** 换手就把 60 秒重新计一遍 */
    private void restartClock() {
        deadline = System.currentTimeMillis() + LIMIT_MS;
        if (!tickerOn) {
            tickerOn = true;
            ui.post(tick);
        }
    }

    private void stopClock() {
        tickerOn = false;
        ui.removeCallbacks(tick);
        deadline = 0;
    }

    /**
     * 时间到：只处理"该我下的那一手"。联机时对方的钟到点了由对方的手机自己跳，
     * 我这边只等一条 skip 消息，免得两边各跳一次把棋盘跳乱。
     */
    private void onTimeUp() {
        if (game.over) return;
        if (online && game.turn != myColor) {
            refresh();   // 显示 0 秒，等对方的 skip
            return;
        }
        skipTurn(game.turn, true);
    }

    /** 超时跳过：棋盘不动，只换人 */
    private void skipTurn(int color, boolean notifyPeer) {
        if (game.over || game.turn != color) return;
        game.turn = color == Game.BLACK ? Game.WHITE : Game.BLACK;
        game.lastX = -1;
        game.lastY = -1;
        deadline = System.currentTimeMillis() + LIMIT_MS;
        if (notifyPeer) pushState();
        toast((color == Game.BLACK ? "黑棋" : "白棋") + "超时，这一手跳过");
        board.invalidate();
        refresh();
        if (!tickerOn) {
            tickerOn = true;
            ui.post(tick);
        }
    }

    /**
     * 把整盘状态推给对方。联机时所有变更（落子、超时、认输、开新局）都走这一条，
     * 对方收到什么就是什么，不会出现"我这边下了、你那边还在等我"的错位。
     */
    private void pushState() {
        if (!online || lan == null) return;
        seq++;
        lan.sendState(game.encode(), seq);
    }

    private void applyState(String data, int n) {
        if (lan != null) lan.sendAck(n);   // 不管是不是重复包，都回一句收到
        if (n <= seq) return;              // 重复包，丢掉
        if (!game.decode(data)) return;
        seq = n;
        resultShown = false;
        deadline = System.currentTimeMillis() + LIMIT_MS;   // 对方刚下完，轮到我开始计时
        if (game.over) {
            closeSheet();
            stopClock();
            board.invalidate();
            refresh();
            showResult();
        } else {
            if (sheet != null) closeSheet();   // 对方开新局：把上一局的结果卡片收掉
            board.invalidate();
            refresh();
            if (!tickerOn) {
                tickerOn = true;
                ui.post(tick);
            }
        }
    }

    private void tap(int x, int y) {
        if (game.over) return;
        if (online && game.turn != myColor) {
            toast("等对方落子");
            return;
        }
        if (!game.play(x, y, game.turn)) return;
        pushState();
        restartClock();
        board.invalidate();
        refresh();
        if (game.over) {
            stopClock();     // 结束（含满盘和棋）就不用再数秒了
            showResult();
        }
    }

    private void refresh() {
        if (game.over) {
            statusText.setText(resultTitle());
            statusText.setTextColor(0xFFFBBF24);
            return;
        }
        String clock = "";
        if (deadline > 0) {
            long left = deadline - System.currentTimeMillis();
            int sec = (int) Math.max(0, Math.ceil(left / 1000.0));
            clock = " · " + sec + "s";
        }
        if (!online) {
            statusText.setText((game.turn == Game.BLACK ? "轮到黑棋" : "轮到白棋") + clock);
            statusText.setTextColor(0xFF22D3EE);
            return;
        }
        boolean mine = game.turn == myColor;
        if (mine) {
            statusText.setText("轮到你（" + (myColor == Game.BLACK ? "黑" : "白") + "）" + clock);
            statusText.setTextColor(0xFF22D3EE);
        } else {
            statusText.setText("等对方落子…" + clock);
            statusText.setTextColor(0xFF8FA3BF);
        }
        peerText.setVisibility(peerName.isEmpty() ? View.GONE : View.VISIBLE);
        if (!peerName.isEmpty()) {
            peerText.setText("对手：" + peerName + " · 我执" + (myColor == Game.BLACK ? "黑" : "白"));
        }
    }

    private void showGame() {
        homeScreen.setVisibility(View.GONE);
        gameScreen.setVisibility(View.VISIBLE);
        restartClock();
        refresh();
    }

    private void backHome() {
        if (lan != null) {
            lan.sendBye();
            lan.close();
            lan = null;
        }
        if (discoverer != null) {
            discoverer.stopDiscover();
            discoverer = null;
        }
        online = false;
        game.over = true;
        stopClock();
        closeSheet();
        gameScreen.setVisibility(View.GONE);
        homeScreen.setVisibility(View.VISIBLE);
    }

    /** 结果一句话：和棋、连五取胜、认输，三种分开说 */
    private String resultTitle() {
        if (game.endReason == Game.END_RESIGN) {
            return game.winner == Game.BLACK ? "白棋认输" : "黑棋认输";
        }
        if (game.endReason == Game.END_DRAW || game.winner == 0) return "和棋";
        return game.winner == Game.BLACK ? "黑棋胜" : "白棋胜";
    }

    /** 结果卡片的第二行说明 */
    private String resultSub() {
        if (game.endReason == Game.END_RESIGN) {
            boolean meWin = online && game.winner == myColor;
            if (online) return meWin ? "对方认输了，这一局你胜" : "你认输了，这一局对方胜";
            return (game.winner == Game.BLACK ? "白棋" : "黑棋") + "认输，点「再来一局」清空棋盘";
        }
        if (game.endReason == Game.END_DRAW || game.winner == 0) {
            return "225 个点全下满了，谁也没连成五个";
        }
        if (online) return game.winner == myColor ? "你赢了" : "你输了";
        return "点「再来一局」清空棋盘";
    }

    private void showResult() {
        if (resultShown) return;
        resultShown = true;

        final Dialog d = newSheet();
        LinearLayout card = sheetCard();

        TextView title = new TextView(this);
        title.setText(resultTitle());
        title.setTextColor(0xFFE2E8F0);
        ts(title, 20);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText(resultSub());
        sub.setTextColor(0xFF8FA3BF);
        ts(sub, 12);
        sub.setPadding(0, dp(8), 0, dp(16));
        card.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView again = new TextView(this);
        again.setText("再来一局");
        ts(again, 14);
        again.setTypeface(null, Typeface.BOLD);
        again.setGravity(Gravity.CENTER);
        again.setTextColor(0xFF0B1220);
        GradientDrawable ag = new GradientDrawable();
        ag.setColor(0xFF22D3EE);
        ag.setCornerRadius(dp(14));
        again.setBackground(ag);
        again.setPadding(0, dp(12), 0, dp(12));
        row.addView(again, weight());

        TextView hall = new TextView(this);
        hall.setText("回大厅");
        ts(hall, 14);
        hall.setGravity(Gravity.CENTER);
        hall.setTextColor(0xFFB8C6DA);
        GradientDrawable hg = new GradientDrawable();
        hg.setColor(0xFF16233A);
        hg.setCornerRadius(dp(14));
        hg.setStroke(dp(1), 0xFF22334D);
        hall.setBackground(hg);
        hall.setPadding(0, dp(12), 0, dp(12));
        row.addView(hall, weight());

        card.addView(row);
        d.setContentView(wrapSheet(card));
        showSheetWindow(d);
        // 输赢卡片必须选一个按钮，点空白处关不掉，免得"认输了还能接着下"
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);
        d.setOnKeyListener((dialog, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                d.dismiss();
                backHome();
                return true;
            }
            return false;
        });

        again.setOnClickListener(v -> {
            d.dismiss();
            resetGame();
            if (online) {
                pushState();   // 新局也整盘同步过去，对方那边跟着清盘
                toast(myColor == Game.BLACK ? "重新开局，你先下" : "重新开局，等对方下");
            }
        });
        hall.setOnClickListener(v -> {
            d.dismiss();
            backHome();
        });
    }

    // ---------------- 联机回调 ----------------

    private class UiListener implements Lan.Listener {
        @Override
        public void onPeer(final String name) {
            ui.post(() -> {
                peerName = name == null ? "" : name;
                closeSheet();
                resetGame();
                restartBtn.setVisibility(online ? View.GONE : View.VISIBLE);
                resignBtn.setVisibility(online ? View.VISIBLE : View.GONE);
                showGame();
                toast("已连上：" + peerName);
            });
        }

        @Override
        public void onState(String data, int n) {
            ui.post(() -> applyState(data, n));
        }

        @Override
        public void onGone(final String why) {
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                toast(why == null ? "连接已断开" : why);
                if (gameScreen.getVisibility() == View.VISIBLE) backHome();
            });
        }
    }

    // ---------------- 弹层 ----------------

    private Dialog newSheet() {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    private LinearLayout sheetCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF141E30);
        g.setCornerRadius(dp(20));
        g.setStroke(dp(1), 0xFF1E2C42);
        card.setBackground(g);
        return card;
    }

    private View wrapSheet(View card) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(14), dp(14), dp(14), dp(24));
        wrap.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrap;
    }

    private void showSheetWindow(Dialog d) {
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.62f);
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        sheet = d;
    }

    /** 等待/连接中的提示面板，消息可以后续更新 */
    private void waitSheet(String msg) {
        closeSheet();
        final Dialog d = newSheet();
        LinearLayout card = sheetCard();

        TextView title = new TextView(this);
        title.setText("局域网对局");
        title.setTextColor(0xFFE2E8F0);
        ts(title, 17);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        sheetMsg = new TextView(this);
        sheetMsg.setText(msg);
        sheetMsg.setTextColor(0xFF9FB0C8);
        ts(sheetMsg, 13);
        sheetMsg.setLineSpacing(dp(4), 1f);
        sheetMsg.setPadding(0, dp(10), 0, dp(16));
        card.addView(sheetMsg);

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        ts(cancel, 14);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(0xFFB8C6DA);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0xFF16233A);
        cg.setCornerRadius(dp(14));
        cg.setStroke(dp(1), 0xFF22334D);
        cancel.setBackground(cg);
        cancel.setPadding(0, dp(12), 0, dp(12));
        cancel.setOnClickListener(v -> {
            if (lan != null) {
                lan.close();
                lan = null;
            }
            online = false;
            closeSheet();
            toast("已取消");
        });
        card.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(wrapSheet(card));
        showSheetWindow(d);
    }

    private void closeSheet() {
        if (sheet != null) {
            try {
                if (sheet.isShowing()) sheet.dismiss();
            } catch (Throwable ignored) {
            }
            sheet = null;
        }
        sheetMsg = null;
    }

    // ---------------- 杂项 ----------------

    @Override
    public void onBackPressed() {
        if (gameScreen.getVisibility() == View.VISIBLE) {
            closeSheet();
            backHome();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (lan != null) {
            lan.sendBye();
            lan.close();
            lan = null;
        }
        if (discoverer != null) {
            discoverer.stopDiscover();
            discoverer = null;
        }
        super.onDestroy();
    }

    private String versionName() {
        try {
            return getString(R.string.build_version).replace("v", "");
        } catch (Throwable t) {
            return "1.0";
        }
    }

    private String roomLabel() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        if (model.isEmpty()) model = "手机";
        if (model.length() > 18) model = model.substring(0, 18);
        return model + " 的五子棋";
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 统一走这里设字号：大字版按 BuildConfig.UI_SCALE 放大，正常版就是原值 */
    private void ts(TextView t, float sp) {
        t.setTextSize(sp * BuildConfig.UI_SCALE);
    }

    /** IP 最后一段，用来给搜索结果排个稳定顺序 */
    private int ipTail(String ip) {
        try {
            String[] p = ip.split("\\.");
            return p.length == 4 ? Integer.parseInt(p[3]) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}