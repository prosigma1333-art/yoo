package com.coolguy4six.blockvalley;
import android.content.Context;
import android.graphics.*;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.opengl.GLSurfaceView;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.os.Build;
import android.view.View;
import java.io.IOException;

/** Touch controls, hotbar and bag. Laid out on a screen 540 units tall. */
class Hud extends View {
    private final WorldRenderer world;
    private final GLSurfaceView gl;
    private final Game game;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), pixels = new Paint();
    private final Bitmap atlas;
    private int atlasSeen;
    private final java.util.Set<Integer> keys = new java.util.HashSet<>();
    private final SoundPool sounds;
    private final java.util.Map<String, int[]> takes = new java.util.HashMap<>();
    private float scale = 1, width = 960, lookX, lookY;
    private int stickFinger = -1, lookFinger = -1, jumpFinger = -1;
    private boolean bag;

    Hud(Context context, WorldRenderer world, GLSurfaceView gl) {
        super(context);
        this.world = world; this.gl = gl; this.game = world.game;
        atlas = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        atlas.setPixels(game.atlas, 0, 256, 0, 0, 256, 256);
        atlasSeen = game.atlasVersion;
        sounds = new SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()).build();
        Object[][] built = {{"grass", .2f, .14f, 14, 90f, .25f}, {"dirt", .2f, .1f, 9, 75f, .45f}, {"stone", .16f, .45f, 5, 190f, .35f},
            {"wood", .18f, .12f, 2, 155f, .9f}, {"leaves", .25f, .6f, 22, 0f, 0f}, {"land", .22f, .06f, 3, 60f, .8f}};
        for (Object[] v : built) {
            String name = (String) v[0];
            int[] ids = new int[3];
            for (int k = 0; k < 3; k++)
                ids[k] = load(context, name + k, Synth.wav((float) v[1], (float) v[2], (int) v[3], (float) v[4], (float) v[5], name.hashCode() + k));
            takes.put(name, ids);
        }
        // A file in assets replaces the built-in sound of the same name.
        for (String name : new String[]{"grass", "dirt", "stone", "wood", "leaves", "land"})
            for (String ext : new String[]{".ogg", ".mp3", ".wav"})
                try { takes.put(name, new int[]{sounds.load(context.getAssets().openFd(name + ext), 1)}); }
                catch (IOException e) { /* no replacement file */ }
        for (java.util.Map.Entry<String, byte[]> e : game.customSounds.entrySet())
            takes.put(e.getKey(), new int[]{load(context, "mod" + e.getKey().hashCode(), e.getValue())});
        game.audio = name -> {
            int[] ids = takes.containsKey(name) ? takes.get(name) : takes.get("stone");
            sounds.play(ids[(int) (Math.random() * ids.length)], 1, 1, 0, 0, 0.92f + (float) Math.random() * 0.16f);
        };
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus();
    }

    private int load(Context context, String name, byte[] data) {
        java.io.File f = new java.io.File(context.getCacheDir(), name);
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(data); }
        catch (IOException e) { game.note = "Sound could not load"; }
        return sounds.load(f.getPath(), 1);
    }

    // ---- keyboard and mouse ----
    boolean key(int code, boolean down) {
        if (code == KeyEvent.KEYCODE_ESCAPE) {
            if (down && !closeBag() && Build.VERSION.SDK_INT >= 26) releasePointerCapture();
            return true;
        }
        boolean fresh = down ? keys.add(code) : !keys.remove(code);
        world.keyX = (keys.contains(KeyEvent.KEYCODE_D) ? 1 : 0) - (keys.contains(KeyEvent.KEYCODE_A) ? 1 : 0);
        world.keyY = (keys.contains(KeyEvent.KEYCODE_S) ? 1 : 0) - (keys.contains(KeyEvent.KEYCODE_W) ? 1 : 0);
        world.jumpKey = keys.contains(KeyEvent.KEYCODE_SPACE);
        if (down && fresh) {
            if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9) game.inventory.selected = code - KeyEvent.KEYCODE_1;
            if (code == KeyEvent.KEYCODE_E && !closeBag()) openBag();
            gl.queueEvent(() -> { for (Game.KeyListener k : game.keyListeners) k.key(code); });
        }
        return code == KeyEvent.KEYCODE_SPACE || (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z)
            || (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9);
    }

    private void look(float dx, float dy) {
        gl.queueEvent(() -> {
            game.yaw -= dx * 0.005f;
            game.pitch = Math.max(-1.55f, Math.min(1.55f, game.pitch - dy * 0.005f));
        });
    }

    @Override public boolean onCapturedPointerEvent(MotionEvent e) {
        if (bag) return true;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) look(e.getX() * 0.6f, e.getY() * 0.6f);
        else if (e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS) {
            if (e.getActionButton() == MotionEvent.BUTTON_PRIMARY) act(false);
            else if (e.getActionButton() == MotionEvent.BUTTON_SECONDARY) act(true);
        } else if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) {
            int move = e.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0 ? 1 : 8;
            game.inventory.selected = (game.inventory.selected + move) % 9;
        }
        return true;
    }

    private void openBag() {
        release();
        bag = true;
        world.paused = true;
        if (Build.VERSION.SDK_INT >= 26) releasePointerCapture();
    }

    void dispose() { sounds.release(); }

    void releaseKeys() {
        keys.clear();
        world.keyX = world.keyY = 0;
        world.jumpKey = false;
        release();
    }

    private RectF slot(int i) { // bag layout: three rows, hotbar underneath
        float size = 56, left = width / 2 - 4.5f * size;
        float x = left + (i % 9) * size, y = i < 9 ? 330 : 140 + (i / 9 - 1) * size;
        return new RectF(x + 3, y + 3, x + size - 3, y + size - 3);
    }
    private RectF hotbar(int i) {
        float x = width / 2 - 234 + i * 52;
        return new RectF(x + 2, 482, x + 50, 530);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        scale = h / 540f;
        width = w / scale;
    }

    @Override protected void onDraw(Canvas c) {
        if (atlasSeen != game.atlasVersion) {
            atlasSeen = game.atlasVersion;
            atlas.setPixels(game.atlas, 0, 256, 0, 0, 256, 256);
        }
        c.scale(scale, scale);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(18);
        if (bag) {
            fill(c, new RectF(width / 2 - 270, 80, width / 2 + 270, 410), 0xf0163a3f);
            paint.setColor(Color.WHITE);
            c.drawText("Your bag (tap to move stacks)", width / 2, 118, paint);
            for (int i = 0; i < Inventory.SIZE; i++) drawSlot(c, slot(i), i);
            circle(c, width / 2 + 235, 115, 26, "X");
            if (game.inventory.count[Inventory.CARRY] > 0) {
                c.drawText("Holding: " + game.blocks.get(game.inventory.id[Inventory.CARRY]).name
                    + " x" + game.inventory.count[Inventory.CARRY], width / 2, 440, paint);
            }
        } else {
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(2);
            c.drawLine(width / 2 - 8, 270, width / 2 + 8, 270, paint);
            c.drawLine(width / 2, 262, width / 2, 278, paint);
            circle(c, 120, 420, 70, "");
            circle(c, 120 + world.stickX * 70, 420 + world.stickY * 70, 28, "");
            circle(c, width - 90, 450, 48, "Jump");
            circle(c, width - 200, 450, 44, "Break");
            circle(c, width - 90, 340, 44, "Place");
            circle(c, width - 90, 230, 36, "Bag");
            for (int i = 0; i < game.buttons.size(); i++)
                circle(c, 60 + 90 * (i / 3), 90 + 90 * (i % 3), 40, game.buttons.get(i).label);
            for (int i = 0; i < 9; i++) drawSlot(c, hotbar(i), i);
            int s = game.inventory.selected;
            paint.setColor(Color.WHITE);
            if (game.inventory.count[s] > 0)
                c.drawText("Holding: " + game.blocks.get(game.inventory.id[s]).name, width / 2, 468, paint);
            for (Game.HudDraw h : game.hudDraws) h.draw(new Game.Painter() {
                public void text(String t, float x, float y, int color) { paint.setColor(color); c.drawText(t, x, y, paint); }
                public void rect(float x, float y, float w, float h2, int color) { paint.setColor(color); c.drawRect(x, y, x + w, y + h2, paint); }
            }, width);
        }
        paint.setColor(Color.WHITE);
        c.drawText(game.note, width / 2, 30, paint);
        postInvalidateOnAnimation();
    }

    private void fill(Canvas c, RectF r, int color) {
        paint.setColor(color);
        c.drawRoundRect(r, 10, 10, paint);
    }
    private void circle(Canvas c, float x, float y, float radius, String text) {
        paint.setColor(0x60000000);
        c.drawCircle(x, y, radius, paint);
        paint.setColor(Color.WHITE);
        c.drawText(text, x, y + 6, paint);
    }
    private void drawSlot(Canvas c, RectF r, int i) {
        fill(c, r, i == game.inventory.selected ? 0xffffb020 : 0x90000000);
        int n = game.inventory.count[i];
        if (n == 0) return;
        Block b = game.blocks.get(game.inventory.id[i]);
        int tx = b.side % 16 * 16, ty = b.side / 16 * 16;
        c.drawBitmap(atlas, new Rect(tx, ty, tx + 16, ty + 16),
            new RectF(r.left + 8, r.top + 8, r.right - 8, r.bottom - 8), pixels);
        paint.setColor(Color.WHITE);
        paint.setTextSize(15);
        c.drawText(String.valueOf(n), r.right - 12, r.bottom - 5, paint);
        paint.setTextSize(18);
    }

    private static boolean near(float x, float y, float cx, float cy, float radius) {
        return Math.hypot(x - cx, y - cy) < radius;
    }
    private void act(final boolean place) {
        gl.queueEvent(() -> {
            game.note = "";
            game.act(place);
        });
    }

    boolean closeBag() {
        if (!bag) return false;
        bag = false;
        world.paused = false;
        gl.queueEvent(() -> game.inventory.stow());
        return true;
    }

    private void press(int finger, float x, float y) {
        if (bag) {
            if (near(x, y, width / 2 + 235, 115, 34)) closeBag();
            for (int i = 0; i < Inventory.SIZE; i++)
                if (slot(i).contains(x, y)) { final int s = i; gl.queueEvent(() -> game.inventory.click(s)); }
            return;
        }
        for (int i = 0; i < 9; i++)
            if (hotbar(i).contains(x, y)) { game.inventory.selected = i; return; }
        for (int i = 0; i < game.buttons.size(); i++)
            if (near(x, y, 60 + 90 * (i / 3), 90 + 90 * (i % 3), 42)) { gl.queueEvent(game.buttons.get(i).action); return; }
        if (near(x, y, width - 90, 450, 52)) { jumpFinger = finger; world.jump = true; }
        else if (near(x, y, width - 200, 450, 48)) act(false);
        else if (near(x, y, width - 90, 340, 48)) act(true);
        else if (near(x, y, width - 90, 230, 40)) {
            openBag();
        } else if (near(x, y, 120, 420, 110)) stickFinger = finger;
        else { lookFinger = finger; lookX = x; lookY = y; }
    }

    private void release() {
        stickFinger = lookFinger = jumpFinger = -1;
        world.stickX = world.stickY = 0;
        world.jump = false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.isFromSource(InputDevice.SOURCE_MOUSE) && !bag && Build.VERSION.SDK_INT >= 26) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { requestFocus(); requestPointerCapture(); }
            return true;
        }
        int action = e.getActionMasked(), i = e.getActionIndex(), finger = e.getPointerId(i);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
            press(finger, e.getX(i) / scale, e.getY(i) / scale);
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) release();
        else if (action == MotionEvent.ACTION_POINTER_UP) {
            if (finger == stickFinger) { stickFinger = -1; world.stickX = world.stickY = 0; }
            if (finger == lookFinger) lookFinger = -1;
            if (finger == jumpFinger) { jumpFinger = -1; world.jump = false; }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int p = 0; p < e.getPointerCount(); p++) {
                float x = e.getX(p) / scale, y = e.getY(p) / scale;
                if (e.getPointerId(p) == stickFinger) {
                    world.stickX = Math.max(-1, Math.min(1, (x - 120) / 70));
                    world.stickY = Math.max(-1, Math.min(1, (y - 420) / 70));
                } else if (e.getPointerId(p) == lookFinger) {
                    final float dx = x - lookX, dy = y - lookY;
                    lookX = x; lookY = y;
                    look(dx, dy);
                }
            }
        }
        return true;
    }
}
