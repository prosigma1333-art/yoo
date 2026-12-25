package com.coolguy4six.blockvalley;
public class Block {
    public interface Action { void run(int x, int y, int z); }
    public final String name;
    public int top, side, bottom;           // atlas tiles
    public boolean unbreakable, glows;
    public String sound = "stone";
    public Action onUse, onBreak, onPlace;
    Block(String name, int top, int side, int bottom) { this.name = name; this.top = top; this.side = side; this.bottom = bottom; }
}
