package com.coolguy4six.blockvalley;
import java.util.Arrays;

/** Examples of the mod API: Blue Ore, TNT and a Moon button. */
public class BuiltInMods implements Mod {
    public void setup(final Game g) {
        int[] ore = new int[256];
        Arrays.fill(ore, 0xff7f7f7f);
        for (int i : new int[]{50, 51, 41, 42, 149, 150, 187, 188}) ore[i] = 0xff35c8ff;
        final int blue = g.addBlock("Blue Ore", ore);
        g.blocks.get(blue).glows = true;
        g.blocks.get(blue).onBreak = (x, y, z) -> g.vy = 16;
        g.addOre(blue, 40, 14);

        int[] red = new int[256];
        Arrays.fill(red, 0xffc0392b);
        Arrays.fill(red, 96, 160, 0xffffffff);
        final int tnt = g.addBlock("TNT", red);
        g.blocks.get(tnt).onUse = (x, y, z) -> {
            for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 3; c++)
                if (a * a + b * b + c * c <= 10 && y + b > 1) g.set(x + a, y + b, z + c, 0);
        };
        g.onNewWorld(() -> g.inventory.add(tnt, 8));
        g.addButton("Moon", () -> g.gravity = g.gravity > 10 ? 8 : 28);
    }
}
