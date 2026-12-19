package com.mrdim.slapmod.common;

/**
 * Slap style is determined server-side from the attacker's movement state
 * (standing, airborne, sprinting, or sprint-jumping) so it cannot be spoofed
 * and is consistent for every player on the server.
 *
 * <p>Every style lands its contact at {@link #CONTACT_TICK} (3 ticks = 150 ms);
 * the camera then focuses the target's butt for a style-specific window.
 */
public enum SlapStyle {
    NORMAL(0, "normal", 1.00F, 12, 3, 2, 4),
    JUMP(1, "jump", 1.35F, 12, 3, 3, 5),
    SPRINT(2, "sprint", 1.75F, 18, 3, 8, 7),
    ULTRA(3, "ultra", 2.60F, 30, 3, 18, 10);

    public static final int CONTACT_TICK = 3;

    private final int id;
    private final String key;
    private final float damageMultiplier;
    private final int fpAnimTicks;
    private final int contactTick;
    private final int focusHoldTicks;
    private final int focusOutTicks;

    SlapStyle(int id, String key, float damageMultiplier, int fpAnimTicks, int contactTick,
              int focusHoldTicks, int focusOutTicks) {
        this.id = id;
        this.key = key;
        this.damageMultiplier = damageMultiplier;
        this.fpAnimTicks = fpAnimTicks;
        this.contactTick = contactTick;
        this.focusHoldTicks = focusHoldTicks;
        this.focusOutTicks = focusOutTicks;
    }

    public int getId() {
        return id;
    }

    public String getKey() {
        return key;
    }

    public float getDamageMultiplier() {
        return damageMultiplier;
    }

    public int getFpAnimTicks() {
        return fpAnimTicks;
    }

    public int getContactTick() {
        return contactTick;
    }

    /** Ticks the camera stays locked on the butt after reaching it, before easing back. */
    public int getFocusHoldTicks() {
        return focusHoldTicks;
    }

    /** Ticks the camera takes to ease from the butt back to the player's normal view. */
    public int getFocusOutTicks() {
        return focusOutTicks;
    }

    /** Total camera focus window: ramp in (contact tick) + hold + ease out. */
    public int getFocusTotalTicks() {
        return contactTick + focusHoldTicks + focusOutTicks;
    }

    /** How long a mob is held facing away so its butt stays toward the attacker. */
    public int getTurnHoldTicks() {
        return fpAnimTicks;
    }

    public boolean isUltra() {
        return this == ULTRA;
    }

    public static SlapStyle byId(int id) {
        for (SlapStyle style : values()) {
            if (style.id == id) {
                return style;
            }
        }
        return NORMAL;
    }
}
