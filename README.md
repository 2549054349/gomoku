# 五子棋 · Gomoku

一个纯 Java 手写的局域网五子棋：两台手机连同一个 Wi-Fi 就能对局，不用服务器、不用账号、没有第三方依赖。

## 为什么写它

在线五子棋要么要注册，要么要开房间码、走公网中转。这个项目只解决一件事：家里人两台手机在同一个路由器下，点开就能下。

## 功能

- **本机对战**：两个人一台手机，轮流点棋盘
- **创建房间**：这台手机当房主，执黑先下，屏幕上显示自己的 IP
- **加入房间**：自动搜索同一 Wi-Fi 下的房间，搜不到可以手填 IP
- **每一手限时 60 秒**：超时这一手作废、棋盘不动，直接换对方下（只由持棋一方执行，不会两边各跳一次）
- **和棋**：225 个点全部下满、谁也没连成五个，判和棋
- **认输 / 再来一局 / 回大厅**：输赢卡片必须选一个按钮，点空白处关不掉
- **大字版、自战版**：同一份代码打 4 个包，包名不同可以装在一台手机上

## 规则

| 项 | 说明 |
|---|---|
| 棋盘 | 15 × 15，无禁手 |
| 胜负 | 横、竖、两条斜线任一方向连成 **5 个或更多** 即胜 |
| 和棋 | 225 个点全部下满、无人连五，判和棋（结束后停表） |
| 限时 | 每手 60 秒，超时跳过这一手，棋盘不动 |
| 先后手 | 本机对战黑先；联机时房主执黑先手，加入方执白 |

## 联机是怎么做的

- **对局通道**：TCP `32200`。不传单步指令，而是每一步都把**整盘状态**（225 格编码 + 回合 + 最后一手 + 是否结束 + 胜方 + 结束方式）发给对方，对方收到就覆盖本地。单步指令一旦错位就会永久失步，传整盘没这个问题。
- **可靠传输**：接收方回 `ack`，发送方每秒重发没被 ack 的状态，弱网下也不会卡住。
- **自动发现**：UDP `32201` 广播。应答格式 `GOMOKU!<roomId>|<roomName>`，用随机 roomId 去重——同一台手机有 Wi-Fi 和 10.x 两张网卡时，同一个房间不会被报成两个。同一房间多个地址时优先保留与本机同 `/24` 的地址。
- **排除假房间**：家用路由器会对任意地址应 SYN，所以扫到 TCP 能连不能算数。加入方先发 `probe`，真房主回 `pong`（带 roomId、房间名）才计入结果。
- **同机自战**：房主侧比较 `getInetAddress()` 与本机 IP，加入侧比较目标 IP 与 `localIp()`；正常版禁止同机自战，自战版放行。

## 4 个变体怎么打

同一份源码，靠 `applicationIdSuffix` 区分，**共用同一个版本号**（变体加 `-PnoBump`，不占号）：

| 包 | applicationId | 差异 |
|---|---|---|
| 五子棋 | `com.handmade.gomoku` | 正常版，禁止同机自战 |
| 五子棋 大字 | `com.handmade.gomoku.mom` | `-PbigFont=true`，字号 ×1.2，禁止同机自战 |
| 五子棋 自战1 | `com.handmade.gomoku.self1` | `-PselfPlay=true -PselfTag=1`，允许同机自战 |
| 五子棋 自战2 | `com.handmade.gomoku.self2` | `-PselfPlay=true -PselfTag=2`，允许同机自战 |

`BuildConfig.ALLOW_SELF_PLAY` 只在 5 处生效（大厅提示文案、`Lan.allowSameDevice` 两处、搜索列表标「（本机）」、`joinAt` 拒绝逻辑），其余代码完全相同。

## 构建

```bash
# 需要 JDK 17 + Android SDK 35
cd <项目目录>
source <你的 toolchain>/env.sh

# 先出变体（-PnoBump 保证不占版本号）
gradle assembleDebug --no-daemon -q -PbigFont=true -PnoBump=true
gradle assembleDebug --no-daemon -q -PselfPlay=true -PselfTag=1 -PnoBump=true
gradle assembleDebug --no-daemon -q -PselfPlay=true -PselfTag=2 -PnoBump=true

# 最后出正常版，这一次会推进版本号
gradle assembleDebug --no-daemon -q
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。版本号由根目录 `version.properties` 的 `code` / `name` 控制：每出一次真正的包 `name` +0.1（满 .9 进位，1.9 → 2.0），`code = 主版本×10 + 次版本`，出包后自动递增；字体变体和自战变体不占版本号。当前为 v1.6（code 16）。

## 已知限制

- 只做局域网，跨网络（不同 Wi-Fi、移动流量）需要公网中转服务器，本版没做
- 需要两台设备连同一个路由器；没有做观战和悔棋
- debug 自签名证书，部分国产 ROM（荣耀、小米等）安装时会弹「未验证应用」，需要手动允许安装

## 版本记录

| 版本 | 变化 |
|---|---|
| v1.0 | 首个版本：本机对战 + 局域网房间 |
| v1.1 | 修复扫网段出现大量假房间（改为 probe/pong 握手） |
| v1.2 | 改为整盘状态同步 + ack 重发，修复分屏自测时两边卡在「等对方落子」 |
| v1.3 | 房间加随机 roomId 去重，双网卡不再重复上报；本机 IP 优先取 192.168 |
| v1.4 | 输赢卡片不可点外部关闭，认输后不能接着下 |
| v1.5 | 黑棋在深色棋盘上提亮，加 60 秒一手限时 |
| v1.6 | 明确和棋：满盘无人连五判和棋；认输不再被当成和棋显示；和棋/结束后停表 |

## 许可

MIT License，见 [LICENSE](LICENSE)。