package dev.baresakuga.nativechrome;

/**
 * Compile-time bridge. Its five bodies are replaced by verified calls to the
 * pinned Bare 2.0.10 layout/defaults/preference manager in PatchDex.
 * No reflection, private Android APIs, or new persistence schema.
 */
final class ToolbarBridge {
    static int[] actions(){throw new IllegalStateException("Unlinked toolbar bridge");}
    static boolean slotAllowed(int slot){throw new IllegalStateException("Unlinked toolbar bridge");}
    static boolean actionAllowed(int action){throw new IllegalStateException("Unlinked toolbar bridge");}
    static String key(int slot){throw new IllegalStateException("Unlinked toolbar bridge");}
    static void writeSwap(int moved,String dest,int displaced,String source){throw new IllegalStateException("Unlinked toolbar bridge");}
}
