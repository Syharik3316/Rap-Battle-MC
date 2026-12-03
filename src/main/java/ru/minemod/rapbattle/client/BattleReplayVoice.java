package ru.minemod.rapbattle.client;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;

final class BattleReplayVoice {
    private final List<byte[]> wav;
    private Clip clip;
    private int round = -1;
    private boolean closed;

    BattleReplayVoice(List<byte[]> wav) { this.wav = wav; }

    synchronized void play(int round, double secondsFromStart) {
        if (closed || this.round == round) return;
        if (clip != null) clip.close();
        clip = null;
        this.round = round;
        byte[] source = wav.get(round);
        if (source.length == 0) return;
        long requested = System.nanoTime();
        CompletableFuture.runAsync(() -> {
            Clip opened = null;
            try (var audio = AudioSystem.getAudioInputStream(new ByteArrayInputStream(source))) {
                opened = AudioSystem.getClip();
                opened.open(audio);
                synchronized (this) {
                    if (closed || this.round != round) return;
                    long offset = (long) (secondsFromStart * 1_000_000) + (System.nanoTime() - requested) / 1000;
                    opened.setMicrosecondPosition(Math.min(offset, opened.getMicrosecondLength()));
                    opened.start();
                    clip = opened;
                    opened = null;
                }
            } catch (Exception error) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not play Rap Battle voice recording", error);
            } finally {
                if (opened != null) opened.close();
            }
        });
    }

    synchronized void close() {
        closed = true;
        if (clip != null) clip.close();
        clip = null;
    }
}
