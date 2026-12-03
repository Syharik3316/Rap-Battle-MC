package ru.minemod.rapbattle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class ServerRecordings {
    private static final Map<UUID, ArrayDeque<Transfer>> active = new HashMap<>();
    private static final Set<UUID> reading = new HashSet<>();
    private static final Map<UUID, ArrayDeque<UUID>> missing = new HashMap<>();
    private static final Map<UUID, Set<UUID>> delivered = new HashMap<>();
    private static final Set<CompletableFuture<Void>> writes = ConcurrentHashMap.newKeySet();

    private static class Transfer {
        final UUID id;
        final byte[] bytes;
        int offset;

        Transfer(UUID id, byte[] bytes) {
            this.id = id;
            this.bytes = bytes;
        }
    }

    private static Path directory(MinecraftServer server) {
        return OnlineArchive.directory(server.getServerDirectory().toPath());
    }

    static void save(MinecraftServer server, OnlineArchive.Entry entry, byte[][] pcm) {
        Path dir = directory(server);
        var future = CompletableFuture.runAsync(() -> {
            byte[] data;
            try {
                data = OnlineArchive.encode(entry, pcm);
            } catch (IOException error) {
                LogUtils.getLogger().error("Could not encode duel {}", entry.id(), error);
                return;
            }
            boolean saved;
            try {
                OnlineArchive.store(dir, entry.id(), data);
                saved = true;
            } catch (IOException error) {
                LogUtils.getLogger().error("Could not save server copy of duel {}", entry.id(), error);
                saved = false;
            }
            boolean serverCopy = saved;
            server.execute(() -> {
                for (UUID id : List.of(entry.hostId(), entry.guestId())) {
                    var player = server.getPlayerList().getPlayer(id);
                    if (player == null) continue;
                    enqueue(player, entry.id(), data);
                    if (!serverCopy) tell(player, "На сервере не хватило места или прав для записи. Твоя копия загружается.");
                }
            });
        });
        writes.add(future);
        future.whenComplete((v, e) -> writes.remove(future));
    }

    private static void enqueue(ServerPlayer p, UUID id, byte[] bytes) {
        var queue = active.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
        if (queue.stream().noneMatch(t -> t.id.equals(id)) && queue.size() < 3)
            queue.add(new Transfer(id, bytes));
    }

    static void tick(MinecraftServer server) {
        var iter = active.entrySet().iterator();
        while (iter.hasNext()) {
            var entry = iter.next();
            var p = server.getPlayerList().getPlayer(entry.getKey());
            if (p == null || p.hasDisconnected()) {
                iter.remove();
                continue;
            }
            var queue = entry.getValue();
            var t = queue.element();
            for (int i = 0; i < 3 && t.offset < t.bytes.length; i++) {
                int end = Math.min(t.bytes.length, t.offset + 24000);
                OnlineNetwork.send(
                        p,
                        new OnlineNetwork.Download(
                                t.id,
                                t.bytes.length,
                                t.offset,
                                Arrays.copyOfRange(t.bytes, t.offset, end)));
                t.offset = end;
            }
            if (t.offset == t.bytes.length) {
                queue.remove();
                delivered.computeIfAbsent(p.getUUID(), k -> new HashSet<>()).add(t.id);
            }
            if (queue.isEmpty()) iter.remove();
        }
        for (var it = missing.entrySet().iterator(); it.hasNext(); ) {
            var item = it.next();
            var p = server.getPlayerList().getPlayer(item.getKey());
            if (p == null || item.getValue().isEmpty()) {
                it.remove();
                continue;
            }
            if (!reading.contains(item.getKey()) && !active.containsKey(item.getKey()))
                fetch(p, item.getValue().remove());
        }
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void join(
            net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)
                || !RapBattle.online(p.server)
                || !BattleNetwork.present(p.connection.connection)) return;
        var dir = directory(p.server);
        var id = p.getUUID();
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                var ids = new ArrayDeque<UUID>();
                                for (var entry : OnlineArchive.list(dir)) {
                                    if (entry.participant(id)
                                            && !Files.exists(receipt(dir, id, entry.id())))
                                        ids.add(entry.id());
                                }
                                return ids;
                            } catch (IOException e) {
                                return new ArrayDeque<UUID>();
                            }
                        })
                .thenAccept(
                        ids ->
                                p.server.execute(
                                        () -> {
                                            if (!p.hasDisconnected() && !ids.isEmpty())
                                                missing.put(id, ids);
                                        }));
    }

    private static Path receipt(Path dir, UUID player, UUID id) {
        return dir.resolve("delivered").resolve(player.toString()).resolve(id.toString());
    }

    static void received(ServerPlayer p, UUID id) {
        var set = delivered.get(p.getUUID());
        if (set == null || !set.remove(id)) return;
        var file = receipt(directory(p.server), p.getUUID(), id);
        CompletableFuture.runAsync(
                () -> {
                    try {
                        Files.createDirectories(file.getParent());
                        Files.write(file, new byte[0]);
                    } catch (IOException e) {
                        LogUtils.getLogger().warn("Could not confirm recording delivery", e);
                    }
                });
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void logout(
            net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        var id = event.getEntity().getUUID();
        missing.remove(id);
        delivered.remove(id);
        active.remove(id);
    }

    static void stop() {
        CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new)).join();
        active.clear();
        reading.clear();
        missing.clear();
        delivered.clear();
    }

    static void commands(CommandDispatcher<CommandSourceStack> d) {
        var base = Commands.literal("rapbattle").requires(s -> RapBattle.enabled(s.getServer()));
        var limits =
                Commands.literal("limit")
                        .requires(
                                s ->
                                        s.hasPermission(4)
                                                || (s.getPlayer() != null
                                                        && s.getServer()
                                                                .isSingleplayerOwner(
                                                                        s.getPlayer()
                                                                                .getGameProfile())));
        for (String key :
                List.of(
                        "mastery.tier1",
                        "mastery.tier2",
                        "mastery.tier3",
                        "online.maxRounds",
                        "online.inviteSeconds",
                        "online.lobbySeconds")) {
            int min = key.endsWith("inviteSeconds") ? 5 : key.endsWith("lobbySeconds") ? 20 : 1;
            int max =
                    key.startsWith("mastery")
                            ? 100
                            : key.endsWith("maxRounds")
                                    ? 5
                                    : key.endsWith("inviteSeconds") ? 120 : 600;
            limits.then(
                    Commands.literal(key)
                            .then(
                                    Commands.argument(
                                                    "value", IntegerArgumentType.integer(min, max))
                                            .executes(
                                                    ctx -> {
                                                        try {
                                                            int value =
                                                                    IntegerArgumentType.getInteger(
                                                                            ctx, "value");
                                                            RapSettings.saveLimit(key, value);
                                                            ctx.getSource()
                                                                    .sendSuccess(
                                                                            () ->
                                                                                    Component
                                                                                            .literal(
                                                                                                    key
                                                                                                            + " = "
                                                                                                            + value),
                                                                            false);
                                                            return 1;
                                                        } catch (IOException e) {
                                                            ctx.getSource()
                                                                    .sendFailure(
                                                                            Component.literal(
                                                                                    "Не удалось"
                                                                                        + " сохранить"
                                                                                        + " лимит."));
                                                            return 0;
                                                        }
                                                    })));
        }
        base.then(limits);
        base.then(
                Commands.literal("judge")
                        .requires(s -> RapBattle.online(s.getServer()) && s.hasPermission(4))
                        .executes(
                                ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    OnlineNetwork.send(
                                            p,
                                            new OnlineNetwork.AdminProfile(
                                                    RapSettings.judgeProfile()));
                                    return 1;
                                }));
        base.then(
                Commands.literal("reload")
                        .requires(s -> s.hasPermission(4))
                        .executes(
                                ctx -> {
                                    RapSettings.load(
                                            net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR
                                                    .get());
                                    ctx.getSource()
                                            .sendSuccess(
                                                    () ->
                                                            Component.literal(
                                                                    "Настройки Rap Battle"
                                                                        + " перечитаны."),
                                                    false);
                                    return 1;
                                }));
        base.then(
                Commands.literal("archive")
                        .requires(s -> RapBattle.online(s.getServer()))
                        .executes(c -> list(c.getSource().getPlayerOrException(), 1))
                        .then(
                                Commands.argument("page", IntegerArgumentType.integer(1, 100000))
                                        .executes(
                                                c ->
                                                        list(
                                                                c.getSource()
                                                                        .getPlayerOrException(),
                                                                IntegerArgumentType.getInteger(
                                                                        c, "page")))));
        base.then(
                Commands.literal("get")
                        .requires(s -> RapBattle.online(s.getServer()))
                        .then(
                                Commands.argument("id", StringArgumentType.word())
                                        .executes(
                                                c -> {
                                                    var p = c.getSource().getPlayerOrException();
                                                    try {
                                                        fetch(
                                                                p,
                                                                UUID.fromString(
                                                                        StringArgumentType
                                                                                .getString(
                                                                                        c, "id")));
                                                    } catch (IllegalArgumentException invalid) {
                                                        tell(p, "Неверный номер записи.");
                                                    }
                                                    return 1;
                                                })));
        d.register(base);
    }

    private static boolean allowed(ServerPlayer p, OnlineArchive.Entry e) {
        return p.hasPermissions(4) || e.participant(p.getUUID());
    }

    private static void tell(ServerPlayer p, String s) {
        p.sendSystemMessage(Component.literal(s));
    }

    private static int list(ServerPlayer p, int page) {
        if (!reading.add(p.getUUID())) return 0;
        var dir = directory(p.server);
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                return OnlineArchive.list(dir);
                            } catch (IOException e) {
                                throw new CompletionException(e);
                            }
                        })
                .whenComplete(
                        (rows, error) ->
                                p.server.execute(
                                        () -> {
                                            reading.remove(p.getUUID());
                                            if (p.hasDisconnected()) return;
                                            if (error != null) {
                                                tell(p, "Архив не прочитан.");
                                                return;
                                            }
                                            var entries =
                                                    rows.stream()
                                                            .filter(e -> allowed(p, e))
                                                            .toList();
                                            int pages = Math.max(1, (entries.size() + 5) / 6);
                                            tell(
                                                    p,
                                                    "Архив дуэлей · "
                                                            + Math.min(page, pages)
                                                            + "/"
                                                            + pages
                                                            + " · нажми на запись для загрузки");
                                            for (var e :
                                                    entries.stream()
                                                            .skip((Math.min(page, pages) - 1L) * 6)
                                                            .limit(6)
                                                            .toList())
                                                p.sendSystemMessage(
                                                        Component.literal(
                                                                        e.host()
                                                                                + " × "
                                                                                + e.guest()
                                                                                + " · "
                                                                                + java.time.Instant
                                                                                        .ofEpochMilli(
                                                                                                e
                                                                                                        .date())
                                                                                        .toString()
                                                                                        .substring(
                                                                                                0,
                                                                                                16))
                                                                .withStyle(
                                                                        s ->
                                                                                s.withUnderlined(
                                                                                                true)
                                                                                        .withClickEvent(
                                                                                                new ClickEvent(
                                                                                                        ClickEvent
                                                                                                                .Action
                                                                                                                .RUN_COMMAND,
                                                                                                        "/rapbattle"
                                                                                                            + " get "
                                                                                                                + e
                                                                                                                        .id()))));
                                            if (page < pages)
                                                p.sendSystemMessage(
                                                        Component.literal("Следующая страница →")
                                                                .withStyle(
                                                                        s ->
                                                                                s.withClickEvent(
                                                                                        new ClickEvent(
                                                                                                ClickEvent
                                                                                                        .Action
                                                                                                        .RUN_COMMAND,
                                                                                                "/rapbattle"
                                                                                                    + " archive"
                                                                                                    + " "
                                                                                                        + (page
                                                                                                                + 1)))));
                                        }));
        return 1;
    }

    private static void fetch(ServerPlayer p, UUID id) {
        if (!reading.add(p.getUUID())) return;
        var dir = directory(p.server);
        boolean admin = p.hasPermissions(4);
        UUID requester = p.getUUID();
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                var e = OnlineArchive.inspect(dir, id);
                                var path = dir.resolve(id + ".zip");
                                if (!e.id().equals(id)
                                        || (!admin && !e.participant(requester))
                                        || Files.size(path) > OnlineArchive.MAX_FILE)
                                    throw new IOException("unavailable");
                                return Files.readAllBytes(path);
                            } catch (IOException | RuntimeException error) {
                                throw new CompletionException(error);
                            }
                        })
                .whenComplete(
                        (bytes, error) ->
                                p.server.execute(
                                        () -> {
                                            reading.remove(requester);
                                            if (p.hasDisconnected()) return;
                                            if (error != null || (admin && !p.hasPermissions(4)))
                                                tell(p, "Запись недоступна.");
                                            else enqueue(p, id, bytes);
                                        }));
    }

    private ServerRecordings() {}
}
