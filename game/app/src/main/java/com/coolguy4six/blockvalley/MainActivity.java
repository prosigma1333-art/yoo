package com.coolguy4six.blockvalley;
import android.app.Activity;
import android.app.AlertDialog;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.Toast;
import java.util.Locale;
import java.util.zip.ZipFile;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.View;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import dalvik.system.DexClassLoader;
import java.io.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final int PICK_MOD = 1;
    private GLSurfaceView gl;
    private WorldRenderer world;
    private Hud hud;
    private Game game;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        game = new Game();
        try (InputStream in = getAssets().open("atlas.png")) {
            Bitmap b = BitmapFactory.decodeStream(in);
            b.getPixels(game.atlas, 0, 256, 0, 0, b.getWidth(), b.getHeight());
        } catch (IOException e) { throw new IllegalStateException(e); }
        game.addButton("Add mod", () -> runOnUiThread(this::pickMod));
        new BuiltInMods().setup(game);
        loadMods();
        game.start(new File(getFilesDir(), "world.dat"));

        world = new WorldRenderer(game, new File(getFilesDir(), "world.dat"));
        gl = new GLSurfaceView(this);
        gl.setEGLContextClientVersion(2);
        gl.setRenderer(world);
        hud = new Hud(this, world, gl);
        FrameLayout root = new FrameLayout(this);
        root.addView(gl);
        root.addView(hud);
        setContentView(root);
        // state is null only on a fresh start, so a reload does not ask twice
        if (state == null && Intent.ACTION_VIEW.equals(getIntent().getAction())) offerMod(getIntent().getData());
    }

    /** A mod is a dex jar with a mod.txt naming its class. */
    private void loadMods() {
        File[] files = new File(getFilesDir(), "mods").listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files);
        for (File f : files) {
            try {
                DexClassLoader loader = new DexClassLoader(f.getPath(), null, null, getClassLoader());
                try (BufferedReader r = new BufferedReader(new InputStreamReader(loader.getResourceAsStream("mod.txt")))) {
                    ((Mod) loader.loadClass(r.readLine().trim()).getDeclaredConstructor().newInstance()).setup(game);
                }
            } catch (Throwable t) { game.note = "Mod failed to load: " + f.getName(); }
        }
    }

    private void pickMod() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, PICK_MOD);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == PICK_MOD && result == RESULT_OK && data != null) offerMod(data.getData());
    }

    /** Called when a file is opened with Block Valley while it is running. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (Intent.ACTION_VIEW.equals(intent.getAction())) offerMod(intent.getData());
    }

    private String fileName(Uri uri) {
        if ("content".equals(uri.getScheme()))
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
            } catch (RuntimeException e) { /* fall back to the path */ }
        return String.valueOf(uri.getLastPathSegment());
    }

    /** Check the file, ask the player, then install it and reload. */
    private void offerMod(Uri uri) {
        if (uri == null) return;
        String name = new File(fileName(uri)).getName().replaceAll("[^A-Za-z0-9._-]", "_");
        if (!name.toLowerCase(Locale.ROOT).endsWith(".bvmod")) { message("Block Valley mods end in .bvmod"); return; }
        final File temp = new File(getCacheDir(), "incoming.bvmod");
        temp.delete();
        try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(temp)) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        } catch (IOException | RuntimeException e) { message("Could not read that file"); return; }
        try (ZipFile zip = new ZipFile(temp)) {
            if (zip.getEntry("mod.txt") == null || zip.getEntry("classes.dex") == null) { message("That mod is missing mod.txt or classes.dex"); return; }
        } catch (IOException e) { message("That file is damaged or not a mod"); return; }
        new AlertDialog.Builder(this)
            .setTitle("Add " + name + "?")
            .setMessage("Mods can run any code inside this game. Only add mods from people you trust. The game will reload.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add mod", (dialog, which) -> {
                File dir = new File(getFilesDir(), "mods");
                dir.mkdirs();
                File target = new File(dir, name);
                target.delete();
                temp.setReadOnly(); // Android 14+ only loads read-only code
                if (temp.renameTo(target)) recreate();
                else message("Could not add mod");
            }).show();
    }

    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) { return hud.key(code, true) || super.onKeyDown(code, e); }
    @Override public boolean onKeyUp(int code, KeyEvent e) { return hud.key(code, false) || super.onKeyUp(code, e); }

    @Override public void onBackPressed() {
        if (!hud.closeBag()) super.onBackPressed();
    }

    @Override protected void onPause() {
        hud.releaseKeys();
        final CountDownLatch done = new CountDownLatch(1);
        gl.queueEvent(() -> { world.saveNow(); done.countDown(); });
        try { done.await(1, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        gl.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        hud.dispose();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        gl.onResume();
    }
}
