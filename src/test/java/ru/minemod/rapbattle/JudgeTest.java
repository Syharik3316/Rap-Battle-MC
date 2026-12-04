package ru.minemod.rapbattle;

import java.nio.file.Files;
import java.util.List;

public final class JudgeTest {
    public static void main(String[] args) throws Exception {
        var temp = Files.createTempDirectory("rapbattle-judge-test-");
        var path = temp.resolve("rapbattle.properties");
        try {
            Files.writeString(path, "judge.provider=openai\njudge.endpoint=http://127.0.0.1:11434/v1/chat/completions\n"
                + "judge.model=fixture-model\nvoice.device=Test mic\n");
            RapSettings.load(temp);
            var old = RapSettings.judgeProfile();
            require(old.mode() == JudgeProfile.Mode.BALANCED && old.connection() == JudgeProfile.Connection.LOCAL
                    && old.criticism() == JudgeProfile.Criticism.STANDARD,
                "Existing Ollama config should migrate to Balanced.");
            var base = new JudgeProfile(JudgeProfile.Mode.BALANCED, JudgeProfile.Connection.OPENAI,
                "https://example.test/v1/", "fixture", "TEST_JUDGE_KEY", JudgeProfile.Criticism.STANDARD);
            require(base.address().getPath().equals("/v1/chat/completions"), "Complete a common OpenAI base URL.");
            var custom = new JudgeProfile(JudgeProfile.Mode.ACCURATE, JudgeProfile.Connection.ANTHROPIC,
                "https://example.test/judge", "fixture", "TEST_JUDGE_KEY", JudgeProfile.Criticism.EXTREME);
            RapSettings.saveJudge(custom, "saved-fixture");
            if (com.sun.jna.Platform.isWindows()) {
                require(!Files.readString(path).contains("saved-fixture"), "Protect the stored key with Windows DPAPI.");
            } else {
                require(Files.getPosixFilePermissions(path).equals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")),
                    "Limit settings with credentials to the local user.");
            }
            RapSettings.load(temp);
            require(RapSettings.judgeAccess().key().equals("saved-fixture") && RapSettings.savedJudgeKey(base).isEmpty(),
                "Reload the key only for its saved provider and URL.");
            require(RapSettings.judgeProfile().equals(custom) && RapSettings.get("voice.device", "").equals("Test mic"),
                "Settings must round trip without dropping the microphone configuration.");
            var sharedVoice = new JudgeProfile(JudgeProfile.Mode.RULES, JudgeProfile.Connection.OPENAI,
                "https://example.test/gateway/v1/chat/completions?version=1", "", "", JudgeProfile.Criticism.STANDARD);
            RapSettings.saveJudge(sharedVoice, "shared-fixture", "whisper-large-v3-turbo");
            RapSettings.load(temp);
            var voice = RapSettings.voiceApi();
            require(voice != null && voice.endpoint().toString().equals("https://example.test/gateway/v1/audio/transcriptions?version=1")
                && voice.key().equals("shared-fixture") && voice.model().equals("whisper-large-v3-turbo"),
                "Whisper uses the saved judge host and key even when the rules judge is selected.");
            RapSettings.saveJudge(sharedVoice, "shared-fixture", "");
            require(RapSettings.voiceApi() == null, "Clearing the field disables the shared transcription API.");
            RapSettings.saveJudge(new JudgeProfile(JudgeProfile.Mode.RULES, custom.connection(),
                custom.endpoint(), custom.model(), custom.keyEnv(), JudgeProfile.Criticism.STANDARD), "");
            RapSettings.load(temp);
            require(RapSettings.savedJudgeKey(custom).isEmpty() && !Files.readString(path).contains("judge.savedKey"),
                "Clearing the key also removes its persisted value.");
            require(JudgeProfile.Mode.FAST.timeout(1) == 30 && JudgeProfile.Mode.BALANCED.timeout(1) == 70
                && JudgeProfile.Mode.ACCURATE.timeout(1) == 110, "Keep the original single-round budgets.");
            require(JudgeProfile.Mode.FAST.timeout(5) == 90 && JudgeProfile.Mode.BALANCED.timeout(5) == 150
                && JudgeProfile.Mode.ACCURATE.timeout(5) == 230, "Allow extra processing time for each additional round.");
            var opts = RapSettings.battleOptions();
            require(opts.comebacks(), "Comebacks default on when loading an existing profile.");
            RapSettings.saveBattleOptions(new RapSettings.BattleOptions(opts.freestyle(),opts.recording(),false,opts.easy(),opts.medium(),opts.hard()));
            RapSettings.load(temp);
            require(!RapSettings.battleOptions().comebacks(), "The reply toggle survives reload.");
            String baseVerse = "один\nдва\nтри\nчетыре";
            String fallback = Comebacks.fallback(new Comebacks.Cue(java.util.UUID.randomUUID(),1,"почини фитиль",2));
            require(fallback.contains("фитиль") && Comebacks.clean("{}",fallback).equals(fallback)
                && Comebacks.replaceLast(baseVerse,fallback).equals("один\nдва\nтри\n"+fallback), "Only the last line becomes a verified reply.");
            for (int round = 1; round <= 5; round++) {
                int mask = BossRhythm.targets("dragon",round);
                require(Integer.bitCount(mask) == 1 && BossRhythm.returnBeat("dragon", round) % 4 == 0
                    && BossRhythm.bonus("dragon",round,mask) == 12
                    && BossRhythm.bonus("dragon",round,~mask) == 0, "The single crystal scores at the start of its bar.");
                for (String boss : List.of("wither", "dragon")) {
                    int back = BossRhythm.returnBeat(boss, round);
                    int start = BossRhythm.quietStart(boss, round);
                    require(back - start == (boss.equals("wither") && round >= 3 ? 8 : 4), "Quiet window fits whole bars.");
                    require(BossRhythm.gain(boss, round, start) == 1 && BossRhythm.gain(boss, round, back) == 1,
                        "Full volume before the fade and on the target beat.");
                    double low = BossRhythm.gain(boss, round, back - 1);
                    require(low > 0 && low < .2 && BossRhythm.gain(boss, round, back - .1) > low,
                        "The beat remains audible and fades back in.");
                }
            }
            require(MobBoasts.line("minecraft:iron_golem","Голем").contains("Мак"), "Golem remembers the poppy.");
            verifyLlmRequests();
            verifyLongFreestyle();
            verifyTimedProbe();
            verifyAccurateGlmBudget();
            verifyStalledGateway();

            for (String line : List.of("е е коса коса", "коса скала зола гитара коса скала зола гитара коса скала зола гитара",
                    "снежок порог вокзал металл")) {
                var verdict = evaluate(line, 100, 100, 4);
                require(!verdict.playerWon() && verdict.reason().contains("Пластинку заело"), verdict.reason());
            }
            require(evaluate("Снежок навалился на старый порог. Я вышел на сцену и сразу замолк. "
                    + "Ты искал мой голос, пока я взорвал вокзал. А бас высекает искры, будто расплавленный металл.",
                    85, 82, 3).playerWon(), "Varied lyrics and timing should still be able to win.");
            var soundOnly = evaluate("", 100, 100, 4);
            require(soundOnly.playerWon() && soundOnly.quote().isEmpty() && !soundOnly.llm(), "Limit scores without a transcript.");
            for (var boss : BossBattle.values()) {
                var plan = RhymeDeck.scripted(boss.bars, java.util.Set.of(), new java.util.Random(19));
                require(plan.bars().size() == (boss == BossBattle.DRAGON ? 5 : 4)
                    && plan.playerRhymes().stream().allMatch(row -> row.size() == 4), "Boss scripts fit the battle packet.");
                require(BattleTimeline.tracks(3).contains(boss.track), "Boss uses an installed beat.");
                require(plan.bars().stream().allMatch(bar -> bar.text().lines().count() == 4), "Playable boss verses.");
            }
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(temp);
        }
        System.out.println("Judge settings migration and fallback repetition, cue-only, and no-transcript cases passed.");
    }

    private static void verifyLlmRequests() throws Exception {
        var fixture = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var received = new java.util.concurrent.atomic.AtomicReference<com.google.gson.JsonObject>();
        String quote = "у крипера фитиль в отпуске";
        String verdict = "{\"winner\":\"player\",\"reason\":\"По простому правилу этого достаточно. Панч в долю\",\"quote\":\"" + quote + "\",\"roast\":\"Фитиль взял отгул\"}";
        fixture.createContext("/", exchange -> {
            try (exchange) {
                received.set(com.google.gson.JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
                String json = new com.google.gson.Gson().toJson(verdict);
                boolean anthropic = exchange.getRequestURI().getPath().endsWith("/messages");
                byte[] reply = (anthropic ? "{\"content\":[{\"type\":\"text\",\"text\":" + json + "}]}"
                    : "{\"choices\":[{\"message\":{\"content\":" + json + "}}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            }
        });
        fixture.start();
        try {
            for (var connection : JudgeProfile.Connection.values()) {
                for (var criticism : JudgeProfile.Criticism.values()) {
                    var profile = new JudgeProfile(JudgeProfile.Mode.FAST, connection,
                        "http://127.0.0.1:" + fixture.getAddress().getPort(), "fixture", "", criticism);
                    var takes = List.of(new BattleNetwork.Take(quote, 88, 82, 2));
                    var result = BattleJudge.judge(new RapSettings.JudgeAccess(profile, ""), "Крипер",
                        List.of("фитиль"), List.of("куплет"), List.of(List.of("", "", "", "")), takes).join();
                    var payload = received.get();
                    require(payload.has("response_format") == (connection == JudgeProfile.Connection.LOCAL),
                        "Request a constrained verdict from local models without changing remote API contracts.");
                    String system = connection == JudgeProfile.Connection.ANTHROPIC ? payload.get("system").getAsString()
                        : payload.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString();
                    require(system.contains(criticism.rubric()) && result.llm() && result.playerWon()
                        && result.quote().equals(quote) && result.reason().equals("Панч в долю"), "Send the selected rubric and display the actual model quote.");
                }
            }
        } finally {
            fixture.stop(0);
        }
    }

    private static BattleJudge.Verdict evaluate(String text, int voice, int rhythm, int hits) {
        return BattleJudge.judge("Овца", List.of("снег"), List.of(
            "Белым снегом лежало руно\nТы из шерсти построил кино\nНа экране один только я\nДаже титры — фамилия «Бя»"),
            List.of(List.of("снежок", "порог", "вокзал", "металл")),
            List.of(new BattleNetwork.Take(text, voice, rhythm, hits))).join();
    }

    private static void verifyLongFreestyle() throws Exception {
        var fixture = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.CopyOnWriteArrayList<com.google.gson.JsonObject>();
        fixture.createContext("/", exchange -> {
            try (exchange) {
                var json = com.google.gson.JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                requests.add(json);
                String result;
                int status;
                if (json.has("max_completion_tokens")) {
                    status = 400;
                    result = "{\"error\":\"Unsupported field: max_completion_tokens\"}";
                } else {
                    status = 200;
                    String system = json.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString();
                    String winner = system.contains("Оба человека") ? "B" : "player";
                    String verdict = "{\"winner\":\"" + winner + "\",\"reason\":\"Бис!\"}";
                    result = "{\"choices\":[{\"message\":{\"content\":" + new com.google.gson.Gson().toJson(verdict) + "}}]}";
                }
                byte[] bytes = result.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        fixture.start();
        try {
            var profile = new JudgeProfile(JudgeProfile.Mode.FAST, JudgeProfile.Connection.OPENAI,
                "http://127.0.0.1:" + fixture.getAddress().getPort(), "fixture", "", JudgeProfile.Criticism.HARD);
            var access = new RapSettings.JudgeAccess(profile, "");
            var takes = java.util.stream.IntStream.range(0, 5).mapToObj(i ->
                new BattleNetwork.Take("Я жонглирую блоками ".repeat(17) + i, 89, 84, 3)).toList();
            var result = BattleJudge.judge(access, "Дракон", java.util.Collections.nCopies(5, "яйцо"),
                java.util.Collections.nCopies(5, "Мой куплет"), java.util.Collections.nCopies(5, List.of("", "", "", "")), takes).join();
            require(result.llm() && requests.size() == 2, "Legacy endpoint returns one real verdict after rejecting the modern token limit.");
            var payload = requests.get(1);
            require(payload.get("max_tokens").equals(requests.get(0).get("max_completion_tokens"))
                && !payload.has("max_completion_tokens"), "Keep the reasoning reserve when negotiating the legacy generation limit.");
            var rounds = userData(payload).getAsJsonArray("раунды");
            require(rounds.size() == 5, "Include every solo round.");
            for (int i = 0; i < rounds.size(); i++) {
                var r = rounds.get(i).getAsJsonObject();
                require(!r.has("cues") && r.get("player").getAsString().equals(takes.get(i).transcript())
                    && r.get("beat").toString().equals("[89,84,3]") && r.get("mob").getAsString().equals("Мой куплет"),
                    "Keep lyrics and timing intact while omitting empty freestyle cues.");
            }
            requests.clear();
            var duel = BattleJudge.duel(access, takes, takes).join();
            require(duel.winner() == 1 && duel.reason().contains("LLM") && requests.size() == 2, "Resolve a five-round PvP verdict.");
            var seats = userData(requests.get(1));
            for (String seat : List.of("A", "B")) {
                var turns = seats.getAsJsonArray(seat);
                require(turns.size() == 5 && turns.get(4).getAsJsonObject().get("player").getAsString().equals(takes.get(4).transcript()),
                    "The final verse of each player reaches the judge.");
            }
        } finally {
            fixture.stop(0);
        }
    }

    private static void verifyTimedProbe() throws Exception {
        var fixture = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.CopyOnWriteArrayList<com.google.gson.JsonObject>();
        String valid = "{\"choices\":[{\"message\":{\"content\":\"{\\\"winner\\\":\\\"player\\\",\\\"reason\\\":\\\"Бис!\\\"}\"}}]}";
        var response = new java.util.concurrent.atomic.AtomicReference<>(valid);
        fixture.createContext("/", exchange -> {
            try (exchange) {
                var input = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                var payload = com.google.gson.JsonParser.parseString(input).getAsJsonObject();
                requests.add(payload);
                boolean reject = payload.has("reasoning_effort") && payload.get("reasoning_effort").getAsString().equals("none");
                byte[] bytes = (reject ? "{\"error\":\"unsupported parameter reasoning_effort\"}" : response.get())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(reject ? 422 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        fixture.start();
        try {
            String url = "http://127.0.0.1:" + fixture.getAddress().getPort();
            for (var mode : List.of(JudgeProfile.Mode.FAST, JudgeProfile.Mode.ACCURATE)) {
                var profile = new JudgeProfile(mode, JudgeProfile.Connection.OPENAI, url,
                    "deepseek-v4-fixture", "", JudgeProfile.Criticism.HARD);
                requests.clear();
                require(BattleJudge.testConnection(profile, "").join().startsWith("Вердикт получен за "), "A valid test verdict reports its elapsed time.");
                if (mode == JudgeProfile.Mode.FAST) {
                    require(requests.size() == 2 && requests.get(0).get("reasoning_effort").getAsString().equals("none")
                        && !requests.get(1).has("reasoning_effort"), "Retry unsupported fast reasoning control once.");
                } else require(requests.size() == 1 && !requests.get(0).has("reasoning_effort"), "Preserve accurate mode reasoning.");
                require(userData(requests.get(0)).getAsJsonArray("раунды").size() == 1, "Probe the same one-round verdict format as a match.");
            }
            var glm = new JudgeProfile(JudgeProfile.Mode.FAST, JudgeProfile.Connection.OPENAI, url,
                "z-ai/glm-5.3-flash", "", JudgeProfile.Criticism.HARD);
            var structured = new com.google.gson.JsonObject();
            var choice = new com.google.gson.JsonObject();
            var message = new com.google.gson.JsonObject();
            message.addProperty("content", "<think>{\"winner\":\"mob\",\"reason\":\"Ignore internal draft\"}</think> Вердикт ниже."
                + "{\"winner\":\"player\",\"reason\":\"Бис!\"} Конец.");
            choice.add("message", message);
            var choices = new com.google.gson.JsonArray();
            choices.add(choice);
            structured.add("choices", choices);
            response.set(structured.toString());
            requests.clear();
            require(BattleJudge.testConnection(glm, "").join().startsWith("Вердикт получен за "), "Read valid JSON surrounded by model prose.");
            require(requests.get(0).get("reasoning_effort").getAsString().equals("low")
                && requests.get(0).getAsJsonObject("response_format").get("type").getAsString().equals("json_object")
                && glm.verdictTimeout(5) == 24, "Fast GLM requests low reasoning and its supported JSON format.");
            var other = new JudgeProfile(JudgeProfile.Mode.FAST, JudgeProfile.Connection.OPENAI, url,
                "other", "", JudgeProfile.Criticism.STANDARD);
            response.set("{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}");
            requests.clear();
            require(BattleJudge.testConnection(other, "").join().startsWith("Ошибка") && requests.size() == 1,
                "HTTP 200 and a plain OK do not pass the judge test; no DeepSeek parameters for other models.");
            response.set("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":null}}]}");
            require(BattleJudge.testConnection(other, "").join().contains("лимит токенов"), "Explain exhausted reasoning budgets.");
        } finally {
            fixture.stop(0);
        }
    }

    private static void verifyAccurateGlmBudget() throws Exception {
        var fixture = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.CopyOnWriteArrayList<com.google.gson.JsonObject>();
        String verdict = "{\"winner\":\"player\",\"reason\":\"Бис!\"}";
        var highContent = new java.util.concurrent.atomic.AtomicReference<com.google.gson.JsonElement>(com.google.gson.JsonNull.INSTANCE);
        fixture.createContext("/", exchange -> {
            try (exchange) {
                var input = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                var payload = com.google.gson.JsonParser.parseString(input).getAsJsonObject();
                requests.add(payload);
                boolean high = payload.get("reasoning_effort").getAsString().equals("high");
                var message = new com.google.gson.JsonObject();
                message.add("content", high ? highContent.get() : new com.google.gson.JsonPrimitive(verdict));
                var choice = new com.google.gson.JsonObject();
                choice.addProperty("finish_reason", high ? "length" : "stop");
                choice.add("message", message);
                var choices = new com.google.gson.JsonArray();
                choices.add(choice);
                var answer = new com.google.gson.JsonObject();
                answer.add("choices", choices);
                byte[] bytes = answer.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        fixture.start();
        try {
            var profile = new JudgeProfile(JudgeProfile.Mode.ACCURATE, JudgeProfile.Connection.OPENAI,
                "http://127.0.0.1:" + fixture.getAddress().getPort(), "glm-5.3-flash", "", JudgeProfile.Criticism.HARD);
            for (var content : List.of(com.google.gson.JsonNull.INSTANCE, new com.google.gson.JsonPrimitive("{\"winner\":\"player\""))) {
                highContent.set(content);
                requests.clear();
                require(BattleJudge.testConnection(profile, "").join().startsWith("Вердикт получен за "), "Recover from exhausted GLM reasoning.");
                require(requests.size() == 2 && requests.get(0).get("max_completion_tokens").getAsInt() == 4096
                    && requests.get(0).get("reasoning_effort").getAsString().equals("high")
                    && requests.get(1).get("reasoning_effort").getAsString().equals("low")
                    && requests.get(1).get("messages").equals(requests.get(0).get("messages")),
                    "Try once at lower effort while retaining all input and the selected judging rubric.");
            }
            highContent.set(new com.google.gson.JsonPrimitive(verdict));
            requests.clear();
            require(BattleJudge.testConnection(profile, "").join().startsWith("Вердикт получен за ") && requests.size() == 1,
                "A complete verdict at the token boundary needs no retry.");
        } finally {
            fixture.stop(0);
        }
    }

    private static void verifyStalledGateway() throws Exception {
        var fixture = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var workers = java.util.concurrent.Executors.newCachedThreadPool();
        fixture.setExecutor(workers);
        var ports = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        var bothStalled = new java.util.concurrent.atomic.AtomicInteger();
        var unblock = new java.util.concurrent.CountDownLatch(1);
        fixture.createContext("/", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                if (exchange.getRequestURI().getPath().equals("/always-stalled")) {
                    bothStalled.incrementAndGet();
                    unblock.await();
                    return;
                }
                ports.add(exchange.getRemoteAddress().getPort());
                if (ports.size() == 1) {
                    unblock.await();
                    return;
                }
                String verdict = "{\"winner\":\"player\",\"reason\":\"Бис!\"}";
                byte[] bytes = ("{\"choices\":[{\"message\":{\"content\":" + new com.google.gson.Gson().toJson(verdict)
                    + "}}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        fixture.start();
        try {
            String url = "http://127.0.0.1:" + fixture.getAddress().getPort();
            var profile = new JudgeProfile(JudgeProfile.Mode.FAST, JudgeProfile.Connection.OPENAI,
                url, "fixture", "", JudgeProfile.Criticism.HARD);
            var offline = new JudgeProfile(profile.mode(), profile.connection(), url + "/always-stalled",
                profile.model(), profile.keyEnv(), profile.criticism());
            var totalFailure = BattleJudge.testConnection(offline, "");
            require(BattleJudge.testConnection(profile, "").get(18, java.util.concurrent.TimeUnit.SECONDS)
                    .startsWith("Вердикт получен за "), "A stalled connection can recover before the full timeout.");
            require(ports.size() == 2 && !ports.get(0).equals(ports.get(1)), "Retry opens a different connection.");
            require(totalFailure.get(24, java.util.concurrent.TimeUnit.SECONDS).contains("истекло время запроса")
                    && bothStalled.get() == 2, "Two stalls share one deadline and return a clear timeout.");
        } finally {
            unblock.countDown();
            fixture.stop(0);
            workers.shutdownNow();
        }
    }

    private static com.google.gson.JsonObject userData(com.google.gson.JsonObject payload) {
        var messages = payload.getAsJsonArray("messages");
        return com.google.gson.JsonParser.parseString(messages.get(messages.size() - 1).getAsJsonObject().get("content").getAsString()).getAsJsonObject();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
