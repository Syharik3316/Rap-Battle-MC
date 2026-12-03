package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.phys.Vec3;
import ru.minemod.rapbattle.BattleTimeline;

final class StageEffects {
    private long started;
    private long nextDrum;
    private long lastDrum;
    private int hits;
    private int bursts;

    void begin(long now) {
        started = now;
        nextDrum = now;
        lastDrum = 0;
        hits = 0;
        bursts = 0;
    }

    double seconds(long now) {
        return started == 0 ? 0 : (now - started) / 1_000_000_000.0;
    }

    float drumPulse(long now) {
        return lastDrum == 0 ? 0 : Math.max(0, 1 - (now - lastDrum) / 210_000_000f);
    }

    void bossRound(Minecraft mc, String boss, int round) {
        boolean dragon = boss.equals("dragon");
        play(mc, dragon ? SoundEvents.NOTE_BLOCK_CHIME.value() : SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(),
            .72f + round * .09f, .8f);
        play(mc, SoundEvents.NOTE_BLOCK_BASEDRUM.value(), .54f, .8f);
    }

    void bossBeat(Minecraft mc, boolean dragon, boolean returning) {
        if (returning) {
            play(mc, dragon ? SoundEvents.AMETHYST_BLOCK_CHIME : SoundEvents.NOTE_BLOCK_BELL.value(), 1.24f, .52f);
        } else {
            play(mc, SoundEvents.WARDEN_HEARTBEAT, dragon ? .84f : .69f, .47f);
        }
    }

    void drum(Minecraft mc, long now) {
        if (now < nextDrum) return;
        double elapsed = seconds(now);
        float rise = (float) Math.min(1, elapsed / 3.2);
        if (elapsed < 4.5 || elapsed % 2.4 < 1.2) {
            lastDrum = now;
            boolean accent = hits++ % 4 == 0;
            play(mc, SoundEvents.NOTE_BLOCK_SNARE.value(), .75f + .56f * rise, .30f + .50f * rise);
            if (accent) play(mc, SoundEvents.NOTE_BLOCK_BASEDRUM.value(), .66f + .20f * rise, .64f);
            if (accent && elapsed < 4.5) play(mc, SoundEvents.NOTE_BLOCK_BASS.value(), .5f + .38f * rise, .48f);
        }
        nextDrum = now + (long) Mth.lerp(rise, 400_000_000.0, 77_000_000.0);
    }

    void outcome(Minecraft mc, long now, boolean won, int mobId, int cold) {
        double elapsed = seconds(now);
        if (!won) {
            if (bursts == 0) {
                bursts = 1;
                play(mc, SoundEvents.NOTE_BLOCK_BASEDRUM.value(), .5f, .9f);
                play(mc, SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), .58f, .8f);
            }
            return;
        }
        if (bursts >= 3 || elapsed < bursts * .34 || mc.level == null || mc.player == null) return;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 forward = mc.player.getLookAngle();
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize();
        var mob = mc.level.getEntity(mobId);
        Vec3 center = eye.add(forward.scale(4));
        if (mob != null) {
            Vec3 toMob = mob.position().add(0, Math.min(2, mob.getBbHeight()), 0).subtract(eye);
            if (toMob.dot(forward) > 1 && toMob.lengthSqr() < 12 * 12) center = eye.add(toMob);
        }
        int side = bursts == 0 ? 0 : bursts == 1 ? -1 : 1;
        Vec3 spark = center.add(right.scale(side * 1.65)).add(0, bursts == 0 ? .7 : 1.6, 0);
        if (bursts == 0) play(mc, SoundEvents.NOTE_BLOCK_CHIME.value(), 1.3f, .75f);
        mc.level.createFireworks(spark.x, spark.y, spark.z, 0, .03, 0, firework(bursts++, cold));
    }

    private static CompoundTag firework(int index, int cold) {
        boolean icy = cold >= 0 && BattleTimeline.degrees(cold) <= -15;
        var star = new CompoundTag();
        star.putByte("Type", (byte) (index == 0 ? FireworkRocketItem.Shape.STAR.getId()
            : FireworkRocketItem.Shape.LARGE_BALL.getId()));
        star.putIntArray("Colors", icy ? new int[] {0xbcecff, 0x59d5ff, 0xebe4ff}
            : new int[] {0xffdc69, 0x87f593, 0xff84b1});
        star.putIntArray("FadeColors", new int[] {0xfeffff, icy ? 0x559bff : 0xffa758});
        star.putBoolean("Trail", true);
        star.putBoolean("Flicker", index == 0);
        var list = new ListTag();
        list.add(star);
        var fireworks = new CompoundTag();
        fireworks.put("Explosions", list);
        return fireworks;
    }

    private static void play(Minecraft mc, SoundEvent sound, float pitch, float volume) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }
}
