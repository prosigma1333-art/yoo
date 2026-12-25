package com.coolguy4six.blockvalley;
import java.io.*;
import java.util.*;

/** World, player and mod API. Plain Java with no Android code. */
public class Game {
    public static final int H = 64;
    public interface Rule { boolean allow(int id, int x, int y, int z); }
    public interface Tick { void tick(float dt); }
    public interface HeightHook { int height(int x, int z, int height); }
    public interface Decorator { void decorate(int cx, int cz, byte[] blocks); } // index: x + 16*(z + 16*y)
    public interface Audio { void play(String name); }
    public interface KeyListener { void key(int androidKeyCode); }
    public interface Painter { void text(String s, float x, float y, int color); void rect(float x, float y, float w, float h, int color); }
    public interface HudDraw { void draw(Painter p, float width); }  // screen is 540 tall
    public Audio audio = name -> {};
    public final List<KeyListener> keyListeners = new ArrayList<>();
    public final List<HudDraw> hudDraws = new ArrayList<>();
    public final Map<String, byte[]> customSounds = new HashMap<>();
    public volatile int atlasVersion;
    public boolean rebuildAll;
    private float stride;

    public static class Button { public final String label; public final Runnable action; Button(String l, Runnable a) { label = l; action = a; } }

    public final List<Block> blocks = new ArrayList<>();
    public final Inventory inventory = new Inventory();
    public final int[] atlas = new int[256 * 256];
    public boolean atlasDirty = true;
    public final Set<Long> dirtyChunks = new HashSet<>();
    public final List<Rule> breakRules = new ArrayList<>(), placeRules = new ArrayList<>();
    public final List<Tick> ticks = new ArrayList<>();
    public final List<HeightHook> heightHooks = new ArrayList<>();
    public final List<Decorator> decorators = new ArrayList<>();
    public final List<Button> buttons = new ArrayList<>();
    private final List<int[]> ores = new ArrayList<>();
    private final List<Runnable> newWorld = new ArrayList<>();
    private final Map<Long, byte[]> chunks = new HashMap<>();
    private final Map<Long, Map<Integer, String>> edits = new HashMap<>();

    public float x = 8.5f, y, z = 8.5f, vy, yaw, pitch;
    public float speed = 4.3f, jumpPower = 8.6f, gravity = 28, reach = 5;
    public int sky = 0xff84b4f8;
    public boolean onGround;
    public String note = "";
    private int seed = new Random().nextInt(), tiles = 8;

    public Game() {
        blocks.add(new Block("Air", 0, 0, 0));
        String[] names = {"Grass", "Dirt", "Stone", "Log", "Leaves", "Planks"};
        int[][] t = {{0, 1, 2}, {2, 2, 2}, {3, 3, 3}, {5, 4, 5}, {6, 6, 6}, {7, 7, 7}};
        String[] sound = {"grass", "dirt", "stone", "wood", "leaves", "wood"};
        for (int i = 0; i < 6; i++) {
            blocks.add(new Block(names[i], t[i][0], t[i][1], t[i][2]));
            blocks.get(i + 1).sound = sound[i];
        }
    }

    // ---- mod API ----
    public int blockId(String name) {
        for (int i = 0; i < blocks.size(); i++) if (blocks.get(i).name.equals(name)) return i;
        return -1;
    }
    /** pixels: 256 ARGB values (16x16). */
    public int addBlock(String name, int[] pixels) {
        if (blockId(name) >= 0) return blockId(name);
        if (blocks.size() > 255) throw new IllegalStateException("Too many blocks");
        int t = addTile(pixels);
        blocks.add(new Block(name, t, t, t));
        return blocks.size() - 1;
    }
    public int addTile(int[] pixels) {
        if (tiles > 255) throw new IllegalStateException("Atlas is full");
        for (int row = 0; row < 16; row++)
            System.arraycopy(pixels, row * 16, atlas, (tiles / 16 * 16 + row) * 256 + tiles % 16 * 16, 16);
        atlasDirty = true;
        atlasVersion++;
        return tiles++;
    }
    /** Retexture any block. */
    public void setTexture(int id, int[] top, int[] side, int[] bottom) {
        Block b = blocks.get(id);
        b.top = addTile(top); b.side = addTile(side); b.bottom = addTile(bottom);
        rebuildAll = true;
    }
    /** A wav, ogg or mp3 file. Use the name in Block.sound or audio.play. */
    public void addSound(String name, byte[] file) { customSounds.put(name, file); }
    public float bob() { return (float) Math.sin(stride * Math.PI / 0.9) * 0.05f; }
    public void addOre(int id, int oneIn, int maxY) { ores.add(new int[]{id, oneIn, maxY}); }
    public void addButton(String label, Runnable action) { buttons.add(new Button(label, action)); }
    public void onNewWorld(Runnable r) { newWorld.add(r); }

    // ---- world ----
    public static long key(int cx, int cz) { return ((long) cx << 32) | (cz & 0xffffffffL); }
    private int hash(int a, int b, int c) {
        int h = seed ^ a * 374761393 ^ b * 668265263 ^ c * 1274126177;
        h = (h ^ (h >>> 13)) * 1103515245;
        return (h ^ (h >>> 16)) & 0x7fffffff;
    }
    private float noise(float px, float pz, int salt) {
        int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
        float fx = px - ix, fz = pz - iz;
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        float a = hash(ix, salt, iz) % 1000, b = hash(ix + 1, salt, iz) % 1000;
        float c = hash(ix, salt, iz + 1) % 1000, d = hash(ix + 1, salt, iz + 1) % 1000;
        float ab = a + (b - a) * fx, cd = c + (d - c) * fx;
        return (ab + (cd - ab) * fz) / 500f - 1;
    }
    private byte[] chunk(int cx, int cz) {
        byte[] a = chunks.get(key(cx, cz));
        if (a != null) return a;
        a = new byte[256 * H];
        int[] tops = new int[256];
        for (int lx = 0; lx < 16; lx++) for (int lz = 0; lz < 16; lz++) {
            int wx = cx * 16 + lx, wz = cz * 16 + lz;
            float peak = Math.max(noise(wx / 80f, wz / 80f, 1), 0);
            int top = 14 + (int) (noise(wx / 28f, wz / 28f, 2) * 6 + peak * peak * 30);
            for (HeightHook h : heightHooks) top = h.height(wx, wz, top);
            top = Math.max(2, Math.min(H - 10, top));
            tops[lx + 16 * lz] = top;
            for (int py = 0; py <= top; py++) {
                int id = py <= top - 3 || top > 27 ? 3 : py == top ? 1 : 2;
                if (id == 3) for (int[] o : ores) if (py <= o[2] && hash(wx, py * 31 + o[0], wz) % o[1] == 0) id = o[0];
                a[lx + 16 * (lz + 16 * py)] = (byte) id;
            }
        }
        for (int lx = 2; lx < 14; lx++) for (int lz = 2; lz < 14; lz++) {
            int base = tops[lx + 16 * lz] + 1;
            if (hash(cx * 16 + lx, 7, cz * 16 + lz) % 90 != 0 || a[lx + 16 * (lz + 16 * (base - 1))] != 1) continue;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 3; dy < 6; dy++)
                if (Math.abs(dx) + Math.abs(dz) < (dy < 5 ? 4 : 2)) a[lx + dx + 16 * (lz + dz + 16 * (base + dy))] = 5;
            for (int dy = 0; dy < 5; dy++) a[lx + 16 * (lz + 16 * (base + dy))] = 4;
        }
        for (Decorator d : decorators) d.decorate(cx, cz, a);
        Map<Integer, String> mine = edits.get(key(cx, cz));
        if (mine != null) for (Map.Entry<Integer, String> e : mine.entrySet()) {
            int id = blockId(e.getValue());
            if (id >= 0) a[e.getKey()] = (byte) id; // blocks of a removed mod stay in the save
        }
        chunks.put(key(cx, cz), a);
        return a;
    }
    public int get(int bx, int by, int bz) {
        if (by < 0) return 3;
        if (by >= H) return 0;
        return chunk(bx >> 4, bz >> 4)[(bx & 15) + 16 * ((bz & 15) + 16 * by)] & 255;
    }
    public void set(int bx, int by, int bz, int id) {
        if (by < 0 || by >= H) return;
        int cell = (bx & 15) + 16 * ((bz & 15) + 16 * by);
        chunk(bx >> 4, bz >> 4)[cell] = (byte) id;
        long k = key(bx >> 4, bz >> 4);
        if (!edits.containsKey(k)) edits.put(k, new HashMap<Integer, String>());
        edits.get(k).put(cell, blocks.get(id).name);
        for (int[] o : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}})
            dirtyChunks.add(key((bx + o[0]) >> 4, (bz + o[1]) >> 4));
    }

    // ---- player ----
    private boolean hits(float px, float py, float pz) {
        for (int a = (int) Math.floor(px - .3f); a <= (int) Math.floor(px + .3f); a++)
            for (int b = (int) Math.floor(py); b <= (int) Math.floor(py + 1.79f); b++)
                for (int c = (int) Math.floor(pz - .3f); c <= (int) Math.floor(pz + .3f); c++)
                    if (get(a, b, c) != 0) return true;
        return false;
    }
    public void respawn() {
        x = z = 8.5f; vy = 0;
        int top = H - 1;
        while (top > 0 && get(8, top, 8) == 0) top--;
        y = top + 1.1f;
    }
    /** mx: right, mz: back, both -1..1. */
    public void update(float dt, float mx, float mz, boolean jump) {
        float len = (float) Math.hypot(mx, mz);
        if (len > 1) { mx /= len; mz /= len; }
        float s = (float) Math.sin(yaw), c = (float) Math.cos(yaw);
        float vx = (mx * c + mz * s) * speed, vz = (mz * c - mx * s) * speed;
        if (jump && onGround) vy = jumpPower;
        vy = Math.max(vy - gravity * dt, -40);
        boolean wasOnGround = onGround;
        float oldX = x, oldZ = z;
        onGround = false;
        int steps = 1 + (int) (Math.max(Math.abs(vy), speed) * dt / .2f);
        float h = dt / steps;
        for (int i = 0; i < steps; i++) {
            if (!hits(x + vx * h, y, z)) x += vx * h;
            if (!hits(x, y, z + vz * h)) z += vz * h;
            if (!hits(x, y + vy * h, z)) y += vy * h;
            else { if (vy < 0) { onGround = true; y = (float) Math.floor(y + vy * h) + 1; } vy = 0; }
        }
        if (y < -10) respawn();
        if (onGround) {
            if (!wasOnGround) audio.play("land");
            stride += (float) Math.hypot(x - oldX, z - oldZ);
            int under = get((int) Math.floor(x), (int) Math.floor(y - 0.1f), (int) Math.floor(z));
            if (stride > 1.8f) { stride = 0; if (under > 0) audio.play(blocks.get(under).sound); }
        }
        for (Tick t : ticks) t.tick(dt);
    }
    /** Break (place=false) or place/use (place=true) at the crosshair. Returns true if something happened. */
    public boolean act(boolean place) {
        float dx = (float) (-Math.sin(yaw) * Math.cos(pitch)), dy = (float) Math.sin(pitch), dz = (float) (-Math.cos(yaw) * Math.cos(pitch));
        int lx = 0, ly = -999, lz = 0;
        for (float d = 0; d < reach; d += .02f) {
            int bx = (int) Math.floor(x + dx * d), by = (int) Math.floor(y + 1.62f + dy * d), bz = (int) Math.floor(z + dz * d);
            int hit = get(bx, by, bz);
            if (hit == 0) { lx = bx; ly = by; lz = bz; continue; }
            return place ? place(hit, bx, by, bz, lx, ly, lz) : dig(hit, bx, by, bz);
        }
        return false;
    }
    private boolean dig(int id, int bx, int by, int bz) {
        Block b = blocks.get(id);
        if (by <= 0 || b.unbreakable) return false;
        for (Rule r : breakRules) if (!r.allow(id, bx, by, bz)) return false;
        if (!inventory.canAdd(id)) { note = "Bag is full"; return false; }
        set(bx, by, bz, 0);
        inventory.add(id, 1);
        audio.play(b.sound);
        if (b.onBreak != null) b.onBreak.run(bx, by, bz);
        return true;
    }
    private boolean place(int hit, int hx, int hy, int hz, int bx, int by, int bz) {
        if (blocks.get(hit).onUse != null) { blocks.get(hit).onUse.run(hx, hy, hz); return true; }
        int s = inventory.selected, id = inventory.id[s];
        if (inventory.count[s] == 0 || by < 0 || by >= H) return false;
        boolean inMe = bx + 1 > x - .3f && bx < x + .3f && by + 1 > y && by < y + 1.8f && bz + 1 > z - .3f && bz < z + .3f;
        if (inMe) return false;
        for (Rule r : placeRules) if (!r.allow(id, bx, by, bz)) return false;
        set(bx, by, bz, id);
        inventory.count[s]--;
        audio.play(blocks.get(id).sound);
        if (blocks.get(id).onPlace != null) blocks.get(id).onPlace.run(bx, by, bz);
        return true;
    }

    // ---- save ----
    public void save(File file) throws IOException {
        File tmp = new File(file.getPath() + ".tmp");
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            o.writeInt(seed); o.writeFloat(x); o.writeFloat(y); o.writeFloat(z);
            for (int i = 0; i <= Inventory.SIZE; i++) {
                o.writeUTF(blocks.get(inventory.id[i]).name); o.writeInt(inventory.count[i]);
            }
            o.writeInt(edits.size());
            for (Map.Entry<Long, Map<Integer, String>> c : edits.entrySet()) {
                o.writeLong(c.getKey()); o.writeInt(c.getValue().size());
                for (Map.Entry<Integer, String> e : c.getValue().entrySet()) { o.writeInt(e.getKey()); o.writeUTF(e.getValue()); }
            }
        }
        if (!tmp.renameTo(file)) throw new IOException("Could not save");
    }
    /** Call after mods are set up. */
    public void start(File file) {
        if (file.exists()) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
                seed = in.readInt(); x = in.readFloat(); y = in.readFloat(); z = in.readFloat();
                for (int i = 0; i <= Inventory.SIZE; i++) {
                    int id = blockId(in.readUTF()), n = in.readInt();
                    if (id > 0) { inventory.id[i] = id; inventory.count[i] = n; }
                }
                for (int c = in.readInt(); c > 0; c--) {
                    Map<Integer, String> m = new HashMap<>();
                    edits.put(in.readLong(), m);
                    for (int n = in.readInt(); n > 0; n--) m.put(in.readInt(), in.readUTF());
                }
                inventory.stow();
                return;
            } catch (IOException e) {
                note = "Save was damaged; started a new world";
                file.renameTo(new File(file.getPath() + ".bad"));
                edits.clear();
            }
        }
        respawn();
        inventory.add(blockId("Planks"), 32);
        for (Runnable r : newWorld) r.run();
    }
}
