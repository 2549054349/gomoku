package com.handmade.gomoku;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * 自绘棋盘：深色底板 + 细网格 + 带高光的棋子，最后一手和连成五子的位置加一圈青色。
 */
public class BoardView extends View {

    public interface TapListener {
        void onTap(int x, int y);
    }

    private Game game;
    private TapListener listener;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boardRect = new RectF();
    private float cell;
    private float gridLeft, gridTop;
    private float padPx;

    public BoardView(Context c) {
        super(c);
    }

    public void setGame(Game g) {
        game = g;
        invalidate();
    }

    public void setTapListener(TapListener l) {
        listener = l;
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (game == null) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float size = Math.min(w, h) - dp(6);
        float left = (w - size) / 2f;
        float top = (h - size) / 2f;
        boardRect.set(left, top, left + size, top + size);

        padPx = size * 0.062f;
        cell = (size - padPx * 2) / (Game.N - 1);
        gridLeft = left + padPx;
        gridTop = top + padPx;

        // 底板
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF121E33);
        cv.drawRoundRect(boardRect, dp(14), dp(14), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(1)));
        p.setColor(0xFF1E3048);
        cv.drawRoundRect(boardRect, dp(14), dp(14), p);

        // 网格
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.9f)));
        p.setColor(0xFF33475F);
        float gEnd = gridLeft + (Game.N - 1) * cell;
        for (int i = 0; i < Game.N; i++) {
            float v = gridTop + (i == 0 ? 0 : i) * cell;
            float u = gridLeft + (i == 0 ? 0 : i) * cell;
            cv.drawLine(gridLeft, v, gEnd, v, p);
            cv.drawLine(u, gridTop, u, gridTop + (Game.N - 1) * cell, p);
        }

        // 星位（15 路盘五个点）
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF4C6484);
        int[][] stars = {{3, 3}, {11, 3}, {7, 7}, {3, 11}, {11, 11}};
        for (int[] s : stars) {
            cv.drawCircle(cx(s[0]), cy(s[1]), Math.max(dp(1.6f), cell * 0.075f), p);
        }

        // 棋子
        for (int y = 0; y < Game.N; y++) {
            for (int x = 0; x < Game.N; x++) {
                int c = game.cell[y][x];
                if (c != Game.EMPTY) drawStone(cv, cx(x), cy(y), c);
            }
        }

        // 连成五子的高亮
        if (game.over && !game.winCells.isEmpty()) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2.4f));
            p.setColor(0xFFFF8A5C);
            for (int[] wc : game.winCells) {
                cv.drawCircle(cx(wc[0]), cy(wc[1]), cell * 0.47f, p);
            }
        }

        // 最后一手：小青点
        if (game.lastX >= 0 && !(game.over && !game.winCells.isEmpty())) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2f));
            p.setColor(0xFF22D3EE);
            cv.drawCircle(cx(game.lastX), cy(game.lastY), cell * 0.24f, p);
        }
    }

    private void drawStone(Canvas cv, float x, float y, int color) {
        float r = cell * 0.43f;
        // 投影
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        cv.drawCircle(x + dp(1.2f), y + dp(1.8f), r, p);

        if (color == Game.BLACK) {
            p.setShader(new RadialGradient(x - r * 0.34f, y - r * 0.4f, r * 1.7f,
                    new int[]{0xFF7A8BA6, 0xFF2A3A52, 0xFF0D1623}, null, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new RadialGradient(x - r * 0.34f, y - r * 0.4f, r * 1.7f,
                    new int[]{0xFFFFFFFF, 0xFFE3EAF3, 0xFFB2C0D2}, null, Shader.TileMode.CLAMP));
        }
        cv.drawCircle(x, y, r, p);
        p.setShader(null);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.8f)));
        p.setColor(color == Game.BLACK ? 0xFF8B9CB5 : 0xFF93A4B9);
        cv.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        if (game == null || listener == null || cell <= 0) return true;
        int ix = Math.round((e.getX() - gridLeft) / cell);
        int iy = Math.round((e.getY() - gridTop) / cell);
        if (!game.inside(ix, iy)) return true;
        float dx = e.getX() - cx(ix);
        float dy = e.getY() - cy(iy);
        if (Math.sqrt(dx * dx + dy * dy) > cell * 0.56f) return true;   // 点得太偏就不算
        listener.onTap(ix, iy);
        return true;
    }

    private float cx(int x) {
        return gridLeft + x * cell;
    }

    private float cy(int y) {
        return gridTop + y * cell;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}