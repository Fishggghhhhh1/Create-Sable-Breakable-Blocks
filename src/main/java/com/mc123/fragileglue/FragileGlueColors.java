package com.mc123.fragileglue;

import java.awt.Color;

/**
 * Selection colours sampled from the vanilla cactus side texture, kept for
 * active, passive/hovered and discardable region states.
 */
public final class FragileGlueColors {
    /** Cactus side highlight #649832. */
    public static final int ACTIVE_GREEN = new Color(100, 152, 50).getRGB();
    /** Cactus side mid-tone #527d26. */
    public static final int PASSIVE_GREEN = new Color(82, 125, 38).getRGB();
    /** Cactus side shadow #39581a. */
    public static final int DISCARD_GREEN = new Color(57, 88, 26).getRGB();
    /** Cactus spine / rim tone #babf95. */
    public static final int CACTUS_SPINE = new Color(186, 191, 149).getRGB();

    private FragileGlueColors() {
    }
}
