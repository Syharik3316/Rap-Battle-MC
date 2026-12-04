package ru.minemod.rapbattle.client;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import ru.minemod.rapbattle.RapSettings;
import ru.minemod.rapbattle.audio.VoiceMeter;

final class VoiceDiagnostics {
    private VoiceDiagnostics() {}

    static CompletableFuture<String> testApi(Supplier<RapSettings.VoiceApi> settings) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var api = settings.get();
                if (api == null) return "Пропущен · модель Whisper не указана";
                // Silence can return an empty transcript. Here the API must return valid transcript JSON.
                VoiceInput.api(api, VoiceInput.wave(new byte[VoiceMeter.RATE * 2]), null);
                return "Подключение работает";
            } catch (Exception error) {
                return failure(error);
            }
        });
    }

    static CompletableFuture<String> transcribe(Supplier<RapSettings.VoiceApi> settings, byte[] pcm) {
        if (pcm.length == 0) return CompletableFuture.completedFuture("Нет записи. Проверь выбранный микрофон.");
        long energy = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 255) | pcm[i + 1] << 8);
            energy += (long) sample * sample;
        }
        if (energy < 2400L * (pcm.length / 2))
            return CompletableFuture.completedFuture("Сигнал слишком тихий. Проверь микрофон и громкость входа.");
        return CompletableFuture.supplyAsync(() -> {
            var mode = RapSettings.get("voice.mode", "");
            try {
                var api = settings.get();
                String text;
                if (api != null) {
                    text = VoiceInput.api(api, VoiceInput.wave(pcm), null);
                } else if (mode.equals("local") && !RapSettings.get("voice.executable", "").isBlank()
                        && !RapSettings.get("voice.modelPath", "").isBlank()) {
                    text = VoiceInput.local(VoiceInput.wave(pcm), false, null);
                } else {
                    return "Распознавание выключено. Укажи модель Whisper в настройках Rap Battle.";
                }
                return text.isBlank() ? "Звук есть, но Whisper не разобрал слова. Повтори громче и разборчивее."
                    : "Распознано: " + text.strip();
            } catch (Exception error) {
                return failure(error);
            }
        });
    }

    private static String failure(Exception error) {
        if (error instanceof VoiceInput.VoiceApiFailure api) return api.detail();
        if (error instanceof java.net.http.HttpTimeoutException) return "Whisper не ответил вовремя";
        if (error instanceof java.net.ConnectException || error instanceof java.net.UnknownHostException) return "Нет соединения с API Whisper";
        if (error instanceof javax.net.ssl.SSLException) return "Ошибка TLS при подключении к Whisper";
        if (error instanceof com.google.gson.JsonParseException || error instanceof IllegalStateException)
            return "API Whisper вернул ответ без корректного текста";
        if (error instanceof IllegalArgumentException && error.getMessage() != null
                && (error.getMessage().startsWith("Для Whisper") || error.getMessage().startsWith("Адрес должен")))
            return error.getMessage();
        if (error instanceof java.io.IOException && "whisper.cpp".equals(error.getMessage())) return "Локальный Whisper не завершил распознавание";
        return "Не удалось получить расшифровку. Проверь адрес и модель Whisper.";
    }
}
