package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import ru.minemod.rapbattle.BattleTimeline;

@Mod.EventBusSubscriber(modid = "rapbattle", value = Dist.CLIENT)
public final class BattleRecord {
    private final BattleTimeline.Recording track;
    private BeatStream playing;
    private SoundInstance adlib;
    private long requested;
    private long epoch;

    BattleRecord(String id, int bpm) {
        track = BattleTimeline.CATALOG.stream().filter(t -> id.equals(t.id()) && t.bpm() == bpm).findFirst().orElse(null);
    }

    private static final class BeatStream extends SimpleSoundInstance implements net.minecraft.client.resources.sounds.TickableSoundInstance {
        @Override public void tick() {}
        @Override public boolean isStopped() { return false; }
        void duck(boolean quiet) { volume = quiet ? .0001f : .72f; }
        volatile long audioStarted;
        BeatStream(String id) {
            super(ResourceLocation.fromNamespaceAndPath("rapbattle", "stage." + id), SoundSource.RECORDS,
                    0.72f, 1, SoundInstance.createUnseededRandom(), false, 0,
                    SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        }
    }

    @SubscribeEvent
    public static void onPlayback(PlayStreamingSourceEvent event) {
        if (event.getSound() instanceof BeatStream stream) stream.audioStarted = System.nanoTime();
    }

    String credit() {
        return track == null ? "Для музыки нужен ресурспак FIDEOLAB"
                : track.label();
    }

    void start() {
        requested = System.nanoTime();
        if (track == null) {
            epoch = requested;
            return;
        }
        Minecraft client = Minecraft.getInstance();
        client.getMusicManager().stopPlaying();
        playing = new BeatStream(track.id());
        client.getSoundManager().play(playing);
    }

    long epoch(long now) {
        if (epoch == 0 && playing != null) {
            long actual = playing.audioStarted;
            if (actual != 0) epoch = actual;
            else if (now - requested > 1_500_000_000L) epoch = requested;
        }
        return epoch;
    }

    void voice(Entity mob, int line, int word, boolean rhyme) {
        if (mob == null || mob.isSilent()) return;
        voice(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()), line, word, rhyme);
    }

    void voice(ResourceLocation type, int line, int word, boolean rhyme) {
        String path = type.getPath();
        String vocal = switch (path) {
            case "mooshroom" -> "cow.ambient";
            case "cave_spider" -> "spider.ambient";
            case "creeper" -> "creeper.hurt";
            case "ender_dragon" -> "ender_dragon.growl";
            case "slime", "magma_cube" -> path + ".squish_small";
            case "warden" -> "warden.listening";
            case "iron_golem", "snow_golem" -> path + ".hurt";
            case "bee" -> "bee.hurt";
            default -> path + ".ambient";
        };
        var key = ResourceLocation.fromNamespaceAndPath(type.getNamespace(), "entity." + vocal);
        if (!BuiltInRegistries.SOUND_EVENT.containsKey(key)) {
            key = ResourceLocation.fromNamespaceAndPath(type.getNamespace(), "entity." + path + ".hurt");
        }
        if (!BuiltInRegistries.SOUND_EVENT.containsKey(key)) return;
        stopVoice();
        float pitch = .91f + (line % 4) * .05f + (word % 3) * .045f - (rhyme ? .08f : 0);
        var listener = Minecraft.getInstance().player;
        if (path.equals("ender_dragon") && listener != null) {
            double angle = 2 * Math.PI * (line + word * .18) / 4;
            var forward = listener.getLookAngle().multiply(1, 0, 1).normalize();
            var side = forward.cross(new net.minecraft.world.phys.Vec3(0, 1, 0));
            var pos = listener.getEyePosition().add(forward.scale(4 * Math.cos(angle))).add(side.scale(4 * Math.sin(angle)));
            adlib = new SimpleSoundInstance(key, SoundSource.VOICE, 1f, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.LINEAR, pos.x, pos.y, pos.z, false);
        } else adlib = new SimpleSoundInstance(key, SoundSource.VOICE, rhyme ? .93f : .78f, pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        Minecraft.getInstance().getSoundManager().play(adlib);
    }

    void duck(boolean quiet) { if (playing != null) playing.duck(quiet); }

    void stopVoice() {
        if (adlib != null) {
            Minecraft.getInstance().getSoundManager().stop(adlib);
            adlib = null;
        }
    }

    void stop() {
        stopVoice();
        if (playing != null) {
            Minecraft.getInstance().getSoundManager().stop(playing);
            playing = null;
        }
    }
}
