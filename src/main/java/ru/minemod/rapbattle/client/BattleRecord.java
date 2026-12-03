package ru.minemod.rapbattle.client;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import java.io.Reader;
import java.util.List;
import java.util.UUID;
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
    private record Track(String id, String artist, String title, int bpm) {}
    private record Catalog(List<Track> tracks) {}
    private final Track track;
    private BeatStream playing;
    private SoundInstance adlib;
    private long requested;
    private long epoch;

    BattleRecord(UUID battleId, int tier) {
        String id = BattleTimeline.trackId(battleId, tier);
        track = findTrack(id, BattleTimeline.bpm(battleId, tier));
    }

    private static Track findTrack(String id, int bpm) {
        var catalog = Minecraft.getInstance().getResourceManager().getResource(
                ResourceLocation.fromNamespaceAndPath("rapbattle", "fideolab.json"));
        if (catalog.isEmpty()) return null;
        try (Reader reader = catalog.get().openAsReader()) {
            return new Gson().fromJson(reader, Catalog.class).tracks().stream()
                    .filter(t -> t != null && id.equals(t.id()) && t.bpm() == bpm).findFirst().orElse(null);
        } catch (Exception error) {
            LogUtils.getLogger().warn("Could not read the rap battle music catalog", error);
            return null;
        }
    }

    private static final class BeatStream extends SimpleSoundInstance {
        volatile long audioStarted;
        BeatStream(String id) {
            super(ResourceLocation.fromNamespaceAndPath("rapbattle", "beat." + id), SoundSource.RECORDS,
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
                : track.artist() + " — " + track.title() + " · " + track.bpm() + " BPM";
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
        var type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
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
        adlib = new SimpleSoundInstance(key, SoundSource.VOICE, rhyme ? .93f : .78f, pitch,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        Minecraft.getInstance().getSoundManager().play(adlib);
    }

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
