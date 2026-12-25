package com.coolguy4six.blockvalley;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import java.io.File;
import java.io.IOException;
import java.nio.*;
import java.util.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Runs the game and draws the world on the GL thread. */
class WorldRenderer implements GLSurfaceView.Renderer {
    private static final int VIEW = 5;
    // direction, light x10, corners (top-left first, clockwise)
    private static final int[][] FACES = {
        {1,0,0, 6, 1,1,1, 1,1,0, 1,0,0, 1,0,1}, {-1,0,0, 6, 0,1,0, 0,1,1, 0,0,1, 0,0,0},
        {0,0,1, 8, 0,1,1, 1,1,1, 1,0,1, 0,0,1}, {0,0,-1, 8, 1,1,0, 0,1,0, 0,0,0, 1,0,0},
        {0,1,0, 10, 0,1,0, 1,1,0, 1,1,1, 0,1,1}, {0,-1,0, 5, 0,0,1, 1,0,1, 1,0,0, 0,0,0}};
    final Game game;
    final File save;
    volatile float stickX, stickY;
    volatile float keyX, keyY;
    volatile boolean jump, jumpKey, paused;
    private final Map<Long, int[]> meshes = new HashMap<>(); // {buffer, vertex count}
    private final float[] proj = new float[16], view = new float[16], mvp = new float[16];
    private final float[] verts = new float[16 * 16 * Game.H * 6 * 6 * 6 / 2];
    private int program, texture, aPos, aUv, aLight, uMvp, uEye, uSky;
    private long last;
    private float sinceSave;

    WorldRenderer(Game game, File save) { this.game = game; this.save = save; }

    void saveNow() {
        try { game.save(save); } catch (IOException e) { game.note = "Could not save"; }
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
            "uniform mat4 m; uniform vec3 eye; attribute vec3 p; attribute vec2 t; attribute float l;"
            + "varying vec2 uv; varying float light; varying float fog;"
            + "void main(){ uv=t; light=l; fog=clamp((distance(p,eye)-55.0)/25.0,0.0,1.0); gl_Position=m*vec4(p,1.0); }"));
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
            "precision mediump float; uniform sampler2D s; uniform vec3 sky; varying vec2 uv; varying float light; varying float fog;"
            + "void main(){ vec4 c=texture2D(s,uv); gl_FragColor=vec4(mix(c.rgb*light,sky,fog),1.0); }"));
        GLES20.glLinkProgram(program);
        aPos = GLES20.glGetAttribLocation(program, "p");
        aUv = GLES20.glGetAttribLocation(program, "t");
        aLight = GLES20.glGetAttribLocation(program, "l");
        uMvp = GLES20.glGetUniformLocation(program, "m");
        uEye = GLES20.glGetUniformLocation(program, "eye");
        uSky = GLES20.glGetUniformLocation(program, "sky");
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        texture = id[0];
        meshes.clear(); // old buffers died with the old context
        game.atlasDirty = true;
        last = System.nanoTime();
    }

    private static int shader(int type, String code) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, code);
        GLES20.glCompileShader(s);
        return s;
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        Matrix.perspectiveM(proj, 0, 75, (float) w / Math.max(h, 1), 0.05f, 200);
    }

    @Override public void onDrawFrame(GL10 gl) {
        long now = System.nanoTime();
        float dt = Math.min((now - last) / 1e9f, 0.05f);
        last = now;
        if (!paused) game.update(dt, stickX + keyX, stickY + keyY, jump || jumpKey);
        if ((sinceSave += dt) > 10) { sinceSave = 0; saveNow(); }
        if (game.atlasDirty) upload();
        if (game.rebuildAll) {
            game.dirtyChunks.addAll(meshes.keySet());
            game.rebuildAll = false;
        }
        stream();

        float r = (game.sky >> 16 & 255) / 255f, g = (game.sky >> 8 & 255) / 255f, b = (game.sky & 255) / 255f;
        GLES20.glClearColor(r, g, b, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_CULL_FACE);
        GLES20.glFrontFace(GLES20.GL_CW);
        Matrix.setIdentityM(view, 0);
        Matrix.rotateM(view, 0, (float) -Math.toDegrees(game.pitch), 1, 0, 0);
        Matrix.rotateM(view, 0, (float) -Math.toDegrees(game.yaw), 0, 1, 0);
        Matrix.translateM(view, 0, -game.x, -(game.y + 1.62f + game.bob()), -game.z);
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniform3f(uEye, game.x, game.y + 1.62f, game.z);
        GLES20.glUniform3f(uSky, r, g, b);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        for (int[] m : meshes.values()) {
            if (m[1] == 0) continue;
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, m[0]);
            attribute(aPos, 3, 0);
            attribute(aUv, 2, 12);
            attribute(aLight, 1, 20);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, m[1]);
        }
    }

    private void attribute(int a, int size, int offset) {
        GLES20.glEnableVertexAttribArray(a);
        GLES20.glVertexAttribPointer(a, size, GLES20.GL_FLOAT, false, 24, offset);
    }

    private void upload() {
        ByteBuffer b = ByteBuffer.allocateDirect(256 * 256 * 4);
        for (int c : game.atlas) b.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
        b.position(0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 256, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b);
        game.atlasDirty = false;
    }

    /** Rebuild edited chunks, then load the nearest missing one. */
    private void stream() {
        int cx = (int) Math.floor(game.x) >> 4, cz = (int) Math.floor(game.z) >> 4;
        Iterator<Map.Entry<Long, int[]>> it = meshes.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, int[]> e = it.next();
            int x = (int) (e.getKey() >> 32), z = (int) e.getKey().longValue();
            if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) > VIEW + 1) {
                GLES20.glDeleteBuffers(1, e.getValue(), 0);
                it.remove();
            } else if (game.dirtyChunks.contains(e.getKey())) build(x, z, e.getValue());
        }
        game.dirtyChunks.clear();
        for (int ring = 0; ring <= VIEW; ring++)
            for (int x = cx - ring; x <= cx + ring; x++)
                for (int z = cz - ring; z <= cz + ring; z++)
                    if (!meshes.containsKey(Game.key(x, z))) {
                        int[] m = new int[2];
                        GLES20.glGenBuffers(1, m, 0);
                        build(x, z, m);
                        meshes.put(Game.key(x, z), m);
                        return;
                    }
    }

    private void build(int cx, int cz, int[] mesh) {
        int n = 0;
        for (int y = 0; y < Game.H; y++) for (int z = cz * 16; z < cz * 16 + 16; z++) for (int x = cx * 16; x < cx * 16 + 16; x++) {
            int id = game.get(x, y, z);
            if (id == 0) continue;
            Block block = game.blocks.get(id);
            for (int[] f : FACES) {
                if (y + f[1] < 0 || game.get(x + f[0], y + f[1], z + f[2]) != 0 || n + 36 > verts.length) continue;
                int tile = f[1] > 0 ? block.top : f[1] < 0 ? block.bottom : block.side;
                float u = (tile % 16) / 16f, v = (tile / 16) / 16f, e = 0.01f / 256, s = 1 / 16f;
                float light = block.glows ? 1 : f[3] / 10f;
                for (int i : new int[]{0, 1, 2, 0, 2, 3}) {
                    verts[n++] = x + f[4 + i * 3];
                    verts[n++] = y + f[5 + i * 3];
                    verts[n++] = z + f[6 + i * 3];
                    verts[n++] = i == 1 || i == 2 ? u + s - e : u + e;
                    verts[n++] = i >= 2 ? v + s - e : v + e;
                    verts[n++] = light;
                }
            }
        }
        FloatBuffer data = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        data.put(verts, 0, n).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, n * 4, data, GLES20.GL_STATIC_DRAW);
        mesh[1] = n / 6;
    }
}
