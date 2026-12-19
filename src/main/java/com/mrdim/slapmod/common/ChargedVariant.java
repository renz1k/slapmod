package com.mrdim.slapmod.common;

/** Charged slap cinematic variants selectable from the Shift + slap-key window. */
public enum ChargedVariant {
    EXCALIBUR_MORGAN(0),
    SLIME(1);

    private final int id;

    ChargedVariant(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public static ChargedVariant byId(int id) {
        for (ChargedVariant variant : values()) {
            if (variant.id == id) {
                return variant;
            }
        }
        return EXCALIBUR_MORGAN;
    }
}
