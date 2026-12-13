package com.handmade.gomoku;

import java.util.ArrayList;
import java.util.List;

/**
 * 棋盘与胜负判定：15×15，无禁手（连成 5 个或更多就算赢）。
 * 只管数据，不碰界面，联机时两边跑同一套判定。
 */
public class Game {

    public static final int N = 15;
    public static final int EMPTY = 0;
    public static final int BLACK = 1;
    public static final int WHITE = 2;

    public final int[][] cell = new int[N][N];

    /** 该谁下 */
    public int turn = BLACK;
    public boolean over;
    /** 结束时 winner 是胜方；和棋时为 0 */
    public int winner;

    /** 结束方式：区分"连五取胜""满盘和棋""认输"，好让界面说人话 */
    public static final int END_NONE = 0;   // 还在下
    public static final int END_WIN = 1;    // 连成五个
    public static final int END_DRAW = 2;   // 225 点下满，无人连五
    public static final int END_RESIGN = 3; // 有人认输
    public int endReason = END_NONE;
    public int lastX = -1, lastY = -1;
    /** 连成五子的那些点，用来高亮 */
    public final List<int[]> winCells = new ArrayList<>();

    public void reset() {
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) cell[y][x] = EMPTY;
        }
        turn = BLACK;
        over = false;
        winner = 0;
        endReason = END_NONE;
        lastX = -1;
        lastY = -1;
        winCells.clear();
    }

    public boolean inside(int x, int y) {
        return x >= 0 && x < N && y >= 0 && y < N;
    }

    public boolean isEmpty(int x, int y) {
        return inside(x, y) && cell[y][x] == EMPTY;
    }

    /** 落子成功返回 true；越界、重复、不是这方回合、已经结束都返回 false */
    public boolean play(int x, int y, int color) {
        if (over || color != turn || !isEmpty(x, y)) return false;
        cell[y][x] = color;
        lastX = x;
        lastY = y;
        if (checkWin(x, y, color)) {
            over = true;
            winner = color;
            endReason = END_WIN;
        } else if (isFull()) {
            over = true;
            winner = 0;
            endReason = END_DRAW;
        } else {
            turn = color == BLACK ? WHITE : BLACK;
        }
        return true;
    }

    public boolean isFull() {
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                if (cell[y][x] == EMPTY) return false;
            }
        }
        return true;
    }

    /** 整盘打成一行字：225 个格子 + 回合 + 最后一手 + 是否结束 + 胜方 + 结束方式 */
    public String encode() {
        StringBuilder sb = new StringBuilder(N * N + 40);
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) sb.append((char) ('0' + cell[y][x]));
        }
        sb.append(';').append(turn)
                .append(';').append(lastX)
                .append(';').append(lastY)
                .append(';').append(over ? 1 : 0)
                .append(';').append(winner)
                .append(';').append(endReason);
        return sb.toString();
    }

    /** 用对方发来的整盘状态覆盖本地，格式见 encode()；第 7 段是后来加的，老包发 6 段也能收 */
    public boolean decode(String s) {
        try {
            String[] p = s.split(";");
            if (p.length < 6 || p[0].length() != N * N) return false;
            for (int i = 0; i < N * N; i++) {
                int v = p[0].charAt(i) - '0';
                if (v < EMPTY || v > WHITE) return false;
                cell[i / N][i % N] = v;
            }
            turn = Integer.parseInt(p[1]);
            lastX = Integer.parseInt(p[2]);
            lastY = Integer.parseInt(p[3]);
            over = "1".equals(p[4]);
            winner = Integer.parseInt(p[5]);
            if (p.length >= 7) {
                endReason = Integer.parseInt(p[6]);
            } else {
                // 老版本没有结束方式：赢家非 0 就是连五，否则算和棋
                endReason = !over ? END_NONE : (winner != 0 ? END_WIN : END_DRAW);
            }
            winCells.clear();
            if (over && endReason == END_WIN && inside(lastX, lastY)) {
                checkWin(lastX, lastY, winner);   // 把连成的那五个再找回来，用来高亮
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static final int[][] DIRS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    /** 从刚下的这一手往四个方向数，够 5 个就连成一线 */
    private boolean checkWin(int x, int y, int color) {
        for (int[] d : DIRS) {
            List<int[]> run = new ArrayList<>();
            run.add(new int[]{x, y});
            for (int s = 1; s <= 4; s++) {
                int nx = x + d[0] * s, ny = y + d[1] * s;
                if (!inside(nx, ny) || cell[ny][nx] != color) break;
                run.add(new int[]{nx, ny});
            }
            for (int s = 1; s <= 4; s++) {
                int nx = x - d[0] * s, ny = y - d[1] * s;
                if (!inside(nx, ny) || cell[ny][nx] != color) break;
                run.add(new int[]{nx, ny});
            }
            if (run.size() >= 5) {
                winCells.clear();
                winCells.addAll(run);
                return true;
            }
        }
        return false;
    }
}