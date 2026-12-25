package com.coolguy4six.blockvalley;
/** Slots 0-8 are the hotbar, 9-35 the bag, 36 the stack being carried. */
public class Inventory {
    public static final int SIZE = 36, CARRY = 36, MAX = 64;
    public final int[] id = new int[37], count = new int[37];
    public int selected;

    public boolean canAdd(int item) {
        for (int i = 0; i < SIZE; i++) if (count[i] == 0 || (id[i] == item && count[i] < MAX)) return true;
        return false;
    }
    /** Returns how many did not fit. */
    public int add(int item, int n) {
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < SIZE && n > 0; i++) {
                if (pass == 0 ? (count[i] == 0 || id[i] != item) : count[i] != 0) continue;
                int move = Math.min(n, MAX - count[i]);
                id[i] = item; count[i] += move; n -= move;
            }
        return n;
    }
    /** Tap: pick up, put down, merge or swap. */
    public void click(int s) {
        if (count[CARRY] > 0 && count[s] > 0 && id[s] == id[CARRY]) {
            int move = Math.min(count[CARRY], MAX - count[s]);
            count[s] += move; count[CARRY] -= move;
            return;
        }
        int i = id[s], c = count[s];
        id[s] = id[CARRY]; count[s] = count[CARRY];
        id[CARRY] = i; count[CARRY] = c;
    }
    /** Put the carried stack back when the bag closes. */
    public void stow() {
        if (count[CARRY] > 0) count[CARRY] = add(id[CARRY], count[CARRY]);
    }
}
