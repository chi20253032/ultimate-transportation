package dev.ut.client.input;

import org.lwjgl.glfw.GLFW;

/**
 * Minecraft reports keys, modifiers and mouse buttons in SDL's numbering since 26.3. The web screens, the
 * browser engines behind them and the text fields of this mod speak GLFW's, so input is translated once, where
 * it comes in. The GLFW constants are compile-time numbers: nothing of GLFW is needed when the game runs.
 */
public final class Keys {
    private static final int[] TO_GLFW = new int[512];

    static {
        java.util.Arrays.fill(TO_GLFW, GLFW.GLFW_KEY_UNKNOWN);
        for (int i = 0; i < 26; i++) TO_GLFW[4 + i] = GLFW.GLFW_KEY_A + i;
        for (int i = 0; i < 9; i++) TO_GLFW[30 + i] = GLFW.GLFW_KEY_1 + i;
        TO_GLFW[39] = GLFW.GLFW_KEY_0;
        for (int i = 0; i < 12; i++) TO_GLFW[58 + i] = GLFW.GLFW_KEY_F1 + i;
        for (int i = 0; i < 9; i++) TO_GLFW[89 + i] = GLFW.GLFW_KEY_KP_1 + i;
        int[][] rest = {
                {40, GLFW.GLFW_KEY_ENTER}, {41, GLFW.GLFW_KEY_ESCAPE}, {42, GLFW.GLFW_KEY_BACKSPACE},
                {43, GLFW.GLFW_KEY_TAB}, {44, GLFW.GLFW_KEY_SPACE}, {45, GLFW.GLFW_KEY_MINUS},
                {46, GLFW.GLFW_KEY_EQUAL}, {47, GLFW.GLFW_KEY_LEFT_BRACKET}, {48, GLFW.GLFW_KEY_RIGHT_BRACKET},
                {49, GLFW.GLFW_KEY_BACKSLASH}, {50, GLFW.GLFW_KEY_BACKSLASH}, {51, GLFW.GLFW_KEY_SEMICOLON},
                {52, GLFW.GLFW_KEY_APOSTROPHE}, {53, GLFW.GLFW_KEY_GRAVE_ACCENT}, {54, GLFW.GLFW_KEY_COMMA},
                {55, GLFW.GLFW_KEY_PERIOD}, {56, GLFW.GLFW_KEY_SLASH}, {57, GLFW.GLFW_KEY_CAPS_LOCK},
                {70, GLFW.GLFW_KEY_PRINT_SCREEN}, {71, GLFW.GLFW_KEY_SCROLL_LOCK}, {72, GLFW.GLFW_KEY_PAUSE},
                {73, GLFW.GLFW_KEY_INSERT}, {74, GLFW.GLFW_KEY_HOME}, {75, GLFW.GLFW_KEY_PAGE_UP},
                {76, GLFW.GLFW_KEY_DELETE}, {77, GLFW.GLFW_KEY_END}, {78, GLFW.GLFW_KEY_PAGE_DOWN},
                {79, GLFW.GLFW_KEY_RIGHT}, {80, GLFW.GLFW_KEY_LEFT}, {81, GLFW.GLFW_KEY_DOWN},
                {82, GLFW.GLFW_KEY_UP}, {83, GLFW.GLFW_KEY_NUM_LOCK}, {84, GLFW.GLFW_KEY_KP_DIVIDE},
                {85, GLFW.GLFW_KEY_KP_MULTIPLY}, {86, GLFW.GLFW_KEY_KP_SUBTRACT}, {87, GLFW.GLFW_KEY_KP_ADD},
                {88, GLFW.GLFW_KEY_KP_ENTER}, {98, GLFW.GLFW_KEY_KP_0}, {99, GLFW.GLFW_KEY_KP_DECIMAL},
                {101, GLFW.GLFW_KEY_MENU}, {103, GLFW.GLFW_KEY_KP_EQUAL}, {224, GLFW.GLFW_KEY_LEFT_CONTROL},
                {225, GLFW.GLFW_KEY_LEFT_SHIFT}, {226, GLFW.GLFW_KEY_LEFT_ALT}, {227, GLFW.GLFW_KEY_LEFT_SUPER},
                {228, GLFW.GLFW_KEY_RIGHT_CONTROL}, {229, GLFW.GLFW_KEY_RIGHT_SHIFT},
                {230, GLFW.GLFW_KEY_RIGHT_ALT}, {231, GLFW.GLFW_KEY_RIGHT_SUPER}};
        for (int[] pair : rest) TO_GLFW[pair[0]] = pair[1];
    }

    private Keys() {
    }

    /** SDL scancode to GLFW key. */
    public static int key(int scancode) {
        return scancode >= 0 && scancode < TO_GLFW.length ? TO_GLFW[scancode] : GLFW.GLFW_KEY_UNKNOWN;
    }

    /** SDL_KMOD mask to GLFW_MOD mask. */
    public static int mods(int sdl) {
        int mods = 0;
        if ((sdl & 0x003) != 0) mods |= GLFW.GLFW_MOD_SHIFT;
        if ((sdl & 0x0C0) != 0) mods |= GLFW.GLFW_MOD_CONTROL;
        if ((sdl & 0x300) != 0) mods |= GLFW.GLFW_MOD_ALT;
        if ((sdl & 0xC00) != 0) mods |= GLFW.GLFW_MOD_SUPER;
        return mods;
    }

    /** SDL counts left, middle, right from 1; GLFW counts left, right, middle from 0. */
    public static int button(int sdl) {
        return switch (sdl) {
            case 1 -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
            case 2 -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
            case 3 -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
            default -> Math.max(0, sdl - 1);
        };
    }
}
