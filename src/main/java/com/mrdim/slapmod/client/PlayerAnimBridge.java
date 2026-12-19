package com.mrdim.slapmod.client;

import com.mrdim.slapmod.SlapMod;
import com.mrdim.slapmod.common.SlapStyle;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Third-person slap animations via playeranimator, one per slap style.
 * Contact keyframe is at tick 3 (150 ms) for every style so it lines up with the sound/impact.
 */
public final class PlayerAnimBridge {
    private static final ResourceLocation SLAP_LAYER_ID = new ResourceLocation(SlapMod.MOD_ID, "slap_layer");
    private static final KeyframeAnimation[] STYLE_ANIMATIONS = new KeyframeAnimation[SlapStyle.values().length];
    private static KeyframeAnimation excaliburAnimation;

    public static void register() {
        for (SlapStyle style : SlapStyle.values()) {
            STYLE_ANIMATIONS[style.ordinal()] = buildAnimation(style);
        }
        excaliburAnimation = buildExcalibur();
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                SLAP_LAYER_ID,
                1500,
                player -> new ModifierLayer<>()
        );
    }

    /**
     * Plays the third-person slap animation for the given player and style.
     *
     * @return true if the animation layer was found and the animation started
     */
    @SuppressWarnings("unchecked")
    public static boolean playSlap(AbstractClientPlayer player, SlapStyle style, boolean hitEntity) {
        KeyframeAnimation animation = STYLE_ANIMATIONS[style.ordinal()];
        if (animation == null) {
            return false;
        }
        IAnimation rawLayer = PlayerAnimationAccess.getPlayerAssociatedData(player).get(SLAP_LAYER_ID);
        if (rawLayer instanceof ModifierLayer<?> layer) {
            ModifierLayer<IAnimation> animLayer = (ModifierLayer<IAnimation>) layer;
            KeyframeAnimationPlayer animPlayer = new KeyframeAnimationPlayer(animation)
                    .setFirstPersonMode(FirstPersonMode.NONE);
            animLayer.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(2, Ease.OUTCUBIC),
                    animPlayer
            );
            return true;
        }
        return false;
    }

    /** Plays the 300-tick charged "Excalibur Alter" body animation (contact keyframe at tick 180). */
    @SuppressWarnings("unchecked")
    public static boolean playExcalibur(AbstractClientPlayer player) {
        KeyframeAnimation animation = excaliburAnimation;
        if (animation == null) {
            return false;
        }
        IAnimation rawLayer = PlayerAnimationAccess.getPlayerAssociatedData(player).get(SLAP_LAYER_ID);
        if (rawLayer instanceof ModifierLayer<?> layer) {
            ModifierLayer<IAnimation> animLayer = (ModifierLayer<IAnimation>) layer;
            KeyframeAnimationPlayer animPlayer = new KeyframeAnimationPlayer(animation)
                    .setFirstPersonMode(FirstPersonMode.NONE);
            animLayer.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(3, Ease.OUTSINE),
                    animPlayer
            );
            return true;
        }
        return false;
    }

    private static KeyframeAnimation buildAnimation(SlapStyle style) {
        return switch (style) {
            case NORMAL -> buildNormal();
            case JUMP -> buildJump();
            case SPRINT -> buildSprint();
            case ULTRA -> buildUltra();
        };
    }

    private static KeyframeAnimation.AnimationBuilder newBuilder(String name, int endTick) {
        KeyframeAnimation.AnimationBuilder builder = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        builder.name = name;
        builder.beginTick = 0;
        builder.endTick = endTick;
        builder.stopTick = endTick;
        builder.isEasingBefore = false;
        return builder;
    }

    private static KeyframeAnimation buildNormal() {
        // 12 ticks: quick wind-up -> snappy whip (contact at tick 3) -> follow-through -> smooth return
        KeyframeAnimation.AnimationBuilder builder = newBuilder("slap_normal", 12);

        add(builder.rightArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 2, -0.45F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 3, -1.48F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 5, -1.10F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 2, -0.38F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 3, 0.58F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 5, 0.72F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 2, 1.15F, Ease.INCUBIC);
        add(builder.rightArm.roll, 3, -0.48F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 5, -0.64F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.bend, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 2, 0.45F, Ease.INCUBIC);
        add(builder.rightArm.bend, 3, 0.14F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.yaw, 2, -0.32F, Ease.INCUBIC);
        add(builder.torso.yaw, 3, 0.36F, Ease.OUTQUAD);
        add(builder.torso.yaw, 5, 0.26F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.pitch, 2, 0.05F, Ease.INCUBIC);
        add(builder.torso.pitch, 3, 0.22F, Ease.OUTQUAD);
        add(builder.torso.pitch, 5, 0.16F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.head.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.yaw, 2, 0.26F, Ease.INCUBIC);
        add(builder.head.yaw, 3, -0.30F, Ease.OUTQUAD);
        add(builder.head.yaw, 5, -0.22F, Ease.OUTCUBIC);
        add(builder.head.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.head.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.pitch, 2, 0.0F, Ease.INCUBIC);
        add(builder.head.pitch, 3, -0.10F, Ease.OUTQUAD);
        add(builder.head.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 2, 0.0F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 3, 0.38F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 2, 0.0F, Ease.INCUBIC);
        add(builder.leftArm.roll, 3, -0.28F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 12, 0.0F, Ease.OUTCUBIC);

        return builder.build();
    }

    private static KeyframeAnimation buildJump() {
        // 12 ticks: both arms / body rise high, then a heavy overhead hammer-slap down (contact tick 3)
        KeyframeAnimation.AnimationBuilder builder = newBuilder("slap_jump", 12);

        add(builder.rightArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 2, -2.55F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 3, -0.62F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 6, -0.85F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 2, -0.18F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 3, 0.28F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 6, 0.22F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 2, 0.35F, Ease.INCUBIC);
        add(builder.rightArm.roll, 3, -0.30F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 6, -0.25F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.bend, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 2, 0.55F, Ease.INCUBIC);
        add(builder.rightArm.bend, 3, 0.10F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.pitch, 2, -0.12F, Ease.INCUBIC);
        add(builder.torso.pitch, 3, 0.55F, Ease.OUTQUAD);
        add(builder.torso.pitch, 6, 0.38F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.yaw, 2, -0.22F, Ease.INCUBIC);
        add(builder.torso.yaw, 3, 0.30F, Ease.OUTQUAD);
        add(builder.torso.yaw, 6, 0.22F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.head.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.pitch, 2, 0.10F, Ease.INCUBIC);
        add(builder.head.pitch, 3, -0.28F, Ease.OUTQUAD);
        add(builder.head.pitch, 6, -0.18F, Ease.OUTCUBIC);
        add(builder.head.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.head.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.yaw, 2, 0.15F, Ease.INCUBIC);
        add(builder.head.yaw, 3, -0.18F, Ease.OUTQUAD);
        add(builder.head.yaw, 6, -0.12F, Ease.OUTCUBIC);
        add(builder.head.yaw, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 2, 0.20F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 3, 0.75F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 6, 0.55F, Ease.OUTCUBIC);
        add(builder.leftArm.pitch, 12, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 2, -0.15F, Ease.INCUBIC);
        add(builder.leftArm.roll, 3, -0.45F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 6, -0.32F, Ease.OUTCUBIC);
        add(builder.leftArm.roll, 12, 0.0F, Ease.OUTCUBIC);

        return builder.build();
    }

    private static KeyframeAnimation buildSprint() {
        // 18 ticks: big torso-winding haymaker, wide sweep (contact tick 3), long follow-through, return
        KeyframeAnimation.AnimationBuilder builder = newBuilder("slap_sprint", 18);

        add(builder.rightArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 2, -0.62F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 3, -1.58F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 7, -1.22F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 12, -1.00F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 2, -0.78F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 3, 0.95F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 7, 1.12F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 12, 0.95F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 2, 1.38F, Ease.INCUBIC);
        add(builder.rightArm.roll, 3, -0.66F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 7, -0.86F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 12, -0.68F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.bend, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 2, 0.50F, Ease.INCUBIC);
        add(builder.rightArm.bend, 3, 0.08F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.yaw, 2, -0.58F, Ease.INCUBIC);
        add(builder.torso.yaw, 3, 0.72F, Ease.OUTQUAD);
        add(builder.torso.yaw, 7, 0.56F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 12, 0.42F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.pitch, 2, -0.08F, Ease.INCUBIC);
        add(builder.torso.pitch, 3, 0.38F, Ease.OUTQUAD);
        add(builder.torso.pitch, 7, 0.30F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.roll, 2, 0.18F, Ease.INCUBIC);
        add(builder.torso.roll, 3, -0.22F, Ease.OUTQUAD);
        add(builder.torso.roll, 7, -0.17F, Ease.OUTCUBIC);
        add(builder.torso.roll, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.head.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.yaw, 2, 0.44F, Ease.INCUBIC);
        add(builder.head.yaw, 3, -0.52F, Ease.OUTQUAD);
        add(builder.head.yaw, 7, -0.40F, Ease.OUTCUBIC);
        add(builder.head.yaw, 12, -0.30F, Ease.OUTCUBIC);
        add(builder.head.yaw, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.head.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.pitch, 2, 0.0F, Ease.INCUBIC);
        add(builder.head.pitch, 3, -0.14F, Ease.OUTQUAD);
        add(builder.head.pitch, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 2, 0.18F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 3, 0.72F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 7, 0.56F, Ease.OUTCUBIC);
        add(builder.leftArm.pitch, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 2, -0.12F, Ease.INCUBIC);
        add(builder.leftArm.roll, 3, -0.48F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 7, -0.36F, Ease.OUTCUBIC);
        add(builder.leftArm.roll, 18, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 2, 0.0F, Ease.INCUBIC);
        add(builder.leftArm.yaw, 3, -0.35F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 18, 0.0F, Ease.OUTCUBIC);

        return builder.build();
    }

    private static KeyframeAnimation buildUltra() {
        // 30 ticks: max wind-up, devastating spin-slap at tick 3, long slow-mo follow-through, return
        KeyframeAnimation.AnimationBuilder builder = newBuilder("slap_ultra", 30);

        add(builder.rightArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 2, -2.40F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 3, -1.72F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 9, -1.30F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 15, -1.08F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 2, -1.18F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 3, 1.30F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 9, 1.50F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 15, 1.22F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 2, 1.78F, Ease.INCUBIC);
        add(builder.rightArm.roll, 3, -0.95F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 9, -1.08F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 15, -0.80F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.bend, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 2, 0.65F, Ease.INCUBIC);
        add(builder.rightArm.bend, 3, 0.05F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 15, 0.10F, Ease.OUTCUBIC);
        add(builder.rightArm.bend, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 2, 0.55F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 3, 1.15F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 9, 0.92F, Ease.OUTCUBIC);
        add(builder.leftArm.pitch, 15, 0.72F, Ease.OUTCUBIC);
        add(builder.leftArm.pitch, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 2, -0.45F, Ease.INCUBIC);
        add(builder.leftArm.roll, 3, -0.80F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 9, -0.66F, Ease.OUTCUBIC);
        add(builder.leftArm.roll, 15, -0.50F, Ease.OUTCUBIC);
        add(builder.leftArm.roll, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 2, 0.30F, Ease.INCUBIC);
        add(builder.leftArm.yaw, 3, -0.55F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.yaw, 2, -0.98F, Ease.INCUBIC);
        add(builder.torso.yaw, 3, 1.04F, Ease.OUTQUAD);
        add(builder.torso.yaw, 9, 0.82F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 15, 0.60F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.pitch, 2, -0.25F, Ease.INCUBIC);
        add(builder.torso.pitch, 3, 0.68F, Ease.OUTQUAD);
        add(builder.torso.pitch, 9, 0.50F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 15, 0.36F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.roll, 2, 0.28F, Ease.INCUBIC);
        add(builder.torso.roll, 3, -0.34F, Ease.OUTQUAD);
        add(builder.torso.roll, 9, -0.24F, Ease.OUTCUBIC);
        add(builder.torso.roll, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.head.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.yaw, 2, 0.74F, Ease.INCUBIC);
        add(builder.head.yaw, 3, -0.80F, Ease.OUTQUAD);
        add(builder.head.yaw, 9, -0.60F, Ease.OUTCUBIC);
        add(builder.head.yaw, 15, -0.42F, Ease.OUTCUBIC);
        add(builder.head.yaw, 30, 0.0F, Ease.OUTCUBIC);

        add(builder.head.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.pitch, 2, 0.18F, Ease.INCUBIC);
        add(builder.head.pitch, 3, -0.24F, Ease.OUTQUAD);
        add(builder.head.pitch, 9, -0.17F, Ease.OUTCUBIC);
        add(builder.head.pitch, 30, 0.0F, Ease.OUTCUBIC);

        return builder.build();
    }

    private static KeyframeAnimation buildExcalibur() {
        // 300 ticks: stance + windup (0-16), aura charge (60-140), explosive swing, contact at 180,
        // trembling slow-motion hold (180-240), then a smooth return to neutral by 300.
        KeyframeAnimation.AnimationBuilder builder = newBuilder("excalibur_alter", 300);

        add(builder.rightArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 10, -2.35F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 16, -2.55F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 60, -2.58F, Ease.INOUTSINE);
        add(builder.rightArm.pitch, 100, -2.68F, Ease.OUTSINE);
        add(builder.rightArm.pitch, 132, -2.80F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 140, -2.65F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 180, -1.60F, Ease.INCUBIC);
        add(builder.rightArm.pitch, 186, -1.50F, Ease.OUTQUAD);
        add(builder.rightArm.pitch, 200, -1.68F, Ease.OUTCUBIC);
        add(builder.rightArm.pitch, 220, -1.62F, Ease.INOUTSINE);
        add(builder.rightArm.pitch, 240, -1.66F, Ease.INOUTSINE);
        add(builder.rightArm.pitch, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 10, -1.10F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 16, -1.25F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 60, -1.28F, Ease.INOUTSINE);
        add(builder.rightArm.yaw, 100, -1.32F, Ease.OUTSINE);
        add(builder.rightArm.yaw, 140, -1.40F, Ease.INOUTSINE);
        add(builder.rightArm.yaw, 180, 1.38F, Ease.INCUBIC);
        add(builder.rightArm.yaw, 186, 1.48F, Ease.OUTQUAD);
        add(builder.rightArm.yaw, 200, 1.30F, Ease.OUTCUBIC);
        add(builder.rightArm.yaw, 240, 1.34F, Ease.INOUTSINE);
        add(builder.rightArm.yaw, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 10, 1.80F, Ease.INCUBIC);
        add(builder.rightArm.roll, 16, 1.95F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 60, 1.98F, Ease.INOUTSINE);
        add(builder.rightArm.roll, 100, 2.05F, Ease.OUTSINE);
        add(builder.rightArm.roll, 140, 2.12F, Ease.INOUTSINE);
        add(builder.rightArm.roll, 180, -1.02F, Ease.INCUBIC);
        add(builder.rightArm.roll, 186, -1.10F, Ease.OUTQUAD);
        add(builder.rightArm.roll, 200, -0.92F, Ease.OUTCUBIC);
        add(builder.rightArm.roll, 240, -0.96F, Ease.INOUTSINE);
        add(builder.rightArm.roll, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.rightArm.bend, 0, 0.0F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 10, 0.68F, Ease.INCUBIC);
        add(builder.rightArm.bend, 16, 0.72F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 100, 0.82F, Ease.OUTSINE);
        add(builder.rightArm.bend, 140, 0.75F, Ease.INOUTSINE);
        add(builder.rightArm.bend, 180, 0.04F, Ease.INCUBIC);
        add(builder.rightArm.bend, 186, 0.02F, Ease.OUTQUAD);
        add(builder.rightArm.bend, 200, 0.08F, Ease.OUTCUBIC);
        add(builder.rightArm.bend, 240, 0.06F, Ease.INOUTSINE);
        add(builder.rightArm.bend, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 10, 0.50F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 16, 0.62F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 100, 0.80F, Ease.OUTSINE);
        add(builder.leftArm.pitch, 140, 0.72F, Ease.INOUTSINE);
        add(builder.leftArm.pitch, 180, 1.18F, Ease.INCUBIC);
        add(builder.leftArm.pitch, 186, 1.25F, Ease.OUTQUAD);
        add(builder.leftArm.pitch, 200, 1.05F, Ease.OUTCUBIC);
        add(builder.leftArm.pitch, 240, 1.08F, Ease.INOUTSINE);
        add(builder.leftArm.pitch, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 16, -0.50F, Ease.OUTQUAD);
        add(builder.leftArm.roll, 100, -0.66F, Ease.OUTSINE);
        add(builder.leftArm.roll, 140, -0.62F, Ease.INOUTSINE);
        add(builder.leftArm.roll, 180, -0.85F, Ease.INCUBIC);
        add(builder.leftArm.roll, 200, -0.72F, Ease.OUTCUBIC);
        add(builder.leftArm.roll, 240, -0.75F, Ease.INOUTSINE);
        add(builder.leftArm.roll, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.leftArm.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 16, 0.35F, Ease.OUTQUAD);
        add(builder.leftArm.yaw, 100, 0.48F, Ease.OUTSINE);
        add(builder.leftArm.yaw, 140, 0.44F, Ease.INOUTSINE);
        add(builder.leftArm.yaw, 180, -0.58F, Ease.INCUBIC);
        add(builder.leftArm.yaw, 200, -0.46F, Ease.OUTCUBIC);
        add(builder.leftArm.yaw, 240, -0.48F, Ease.INOUTSINE);
        add(builder.leftArm.yaw, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.yaw, 10, -0.90F, Ease.INCUBIC);
        add(builder.torso.yaw, 16, -1.05F, Ease.OUTQUAD);
        add(builder.torso.yaw, 60, -1.10F, Ease.INOUTSINE);
        add(builder.torso.yaw, 100, -1.18F, Ease.OUTSINE);
        add(builder.torso.yaw, 140, -1.28F, Ease.INOUTSINE);
        add(builder.torso.yaw, 180, 1.12F, Ease.INCUBIC);
        add(builder.torso.yaw, 186, 1.20F, Ease.OUTQUAD);
        add(builder.torso.yaw, 200, 1.02F, Ease.OUTCUBIC);
        add(builder.torso.yaw, 240, 1.04F, Ease.INOUTSINE);
        add(builder.torso.yaw, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.pitch, 10, -0.22F, Ease.INCUBIC);
        add(builder.torso.pitch, 16, -0.28F, Ease.OUTQUAD);
        add(builder.torso.pitch, 100, -0.34F, Ease.OUTSINE);
        add(builder.torso.pitch, 140, -0.30F, Ease.INOUTSINE);
        add(builder.torso.pitch, 180, 0.72F, Ease.INCUBIC);
        add(builder.torso.pitch, 186, 0.80F, Ease.OUTQUAD);
        add(builder.torso.pitch, 200, 0.60F, Ease.OUTCUBIC);
        add(builder.torso.pitch, 240, 0.55F, Ease.INOUTSINE);
        add(builder.torso.pitch, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.torso.roll, 0, 0.0F, Ease.OUTQUAD);
        add(builder.torso.roll, 16, 0.28F, Ease.OUTQUAD);
        add(builder.torso.roll, 100, 0.36F, Ease.OUTSINE);
        add(builder.torso.roll, 140, 0.40F, Ease.INOUTSINE);
        add(builder.torso.roll, 180, -0.38F, Ease.INCUBIC);
        add(builder.torso.roll, 200, -0.28F, Ease.OUTCUBIC);
        add(builder.torso.roll, 240, -0.30F, Ease.INOUTSINE);
        add(builder.torso.roll, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.head.yaw, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.yaw, 10, 0.66F, Ease.INCUBIC);
        add(builder.head.yaw, 16, 0.80F, Ease.OUTQUAD);
        add(builder.head.yaw, 100, 0.90F, Ease.OUTSINE);
        add(builder.head.yaw, 140, 0.96F, Ease.INOUTSINE);
        add(builder.head.yaw, 180, -0.86F, Ease.INCUBIC);
        add(builder.head.yaw, 186, -0.90F, Ease.OUTQUAD);
        add(builder.head.yaw, 200, -0.72F, Ease.OUTCUBIC);
        add(builder.head.yaw, 240, -0.60F, Ease.INOUTSINE);
        add(builder.head.yaw, 300, 0.0F, Ease.OUTCUBIC);

        add(builder.head.pitch, 0, 0.0F, Ease.OUTQUAD);
        add(builder.head.pitch, 16, 0.16F, Ease.OUTQUAD);
        add(builder.head.pitch, 100, 0.22F, Ease.OUTSINE);
        add(builder.head.pitch, 140, 0.20F, Ease.INOUTSINE);
        add(builder.head.pitch, 180, -0.24F, Ease.INCUBIC);
        add(builder.head.pitch, 200, -0.16F, Ease.OUTCUBIC);
        add(builder.head.pitch, 240, -0.14F, Ease.INOUTSINE);
        add(builder.head.pitch, 300, 0.0F, Ease.OUTCUBIC);

        return builder.build();
    }

    private static void add(KeyframeAnimation.StateCollection.State state, int tick, float value, Ease ease) {
        state.addKeyFrame(tick, value, ease);
    }

    private PlayerAnimBridge() {}
}
