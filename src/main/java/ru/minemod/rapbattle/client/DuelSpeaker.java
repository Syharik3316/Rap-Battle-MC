package ru.minemod.rapbattle.client;

import java.util.concurrent.ArrayBlockingQueue;

import javax.sound.sampled.*;

final class DuelSpeaker implements AutoCloseable {
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(25);
    private Thread worker;
    private volatile boolean closed;
    private volatile SourceDataLine output;

    void play(byte[] pcm) {
        if (closed) return;
        if (worker == null) {
            worker = new Thread(this::stream, "Rap Battle opponent voice");
            worker.setDaemon(true);
            worker.start();
        }
        if (!queue.offer(pcm)) {
            queue.poll();
            queue.offer(pcm);
        }
    }

    private void stream() {
        var format = new AudioFormat(16000, 16, 1, true, false);
        try (var line = AudioSystem.getSourceDataLine(format)) {
            line.open(format, 6400);
            output = line;
            line.start();
            while (!closed) {
                byte[] frame = queue.take();
                line.write(frame, 0, frame.length);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (LineUnavailableException | IllegalArgumentException ignored) {
            closed = true;
        } finally {
            output = null;
        }
    }

    public void close() {
        closed = true;
        if (worker != null) worker.interrupt();
        var line = output;
        if (line != null) {
            line.stop();
            line.flush();
            line.close();
        }
        queue.clear();
    }
}
