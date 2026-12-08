package com.example.pixbot;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Verwaltet alle aktiven PixBots auf dem Server (Spawnen, Loeschen, Tick, Join-Sync, Respawn bei Skin-Update).
 */
public final class PixBotManager {
    private static final Map<String, PixBotPlayer> BOTS = new LinkedHashMap<>();
    private static PixBotPlayer.Difficulty defaultDifficulty = PixBotPlayer.Difficulty.NORMAL;
    private static MinecraftServer currentServer = null;

    private PixBotManager() {}

    public static void setServer(MinecraftServer server) {
        currentServer = server;
    }

    public static PixBotPlayer.Difficulty getDefaultDifficulty() {
        return defaultDifficulty;
    }

    public static void setDefaultDifficulty(PixBotPlayer.Difficulty diff) {
        if (diff != null) defaultDifficulty = diff;
    }

    public static String normalizeBotName(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            for (int n = 1; n <= 999; n++) {
                String cand = String.format("bot%03d", n);
                if (!BOTS.containsKey(cand)) return cand;
            }
            return "bot001";
        }
        String clean = rawId.trim().toLowerCase(Locale.ROOT).replace(" ", "");
        if (clean.startsWith("bot")) {
            clean = clean.substring(3);
        }
        if (clean.isEmpty()) {
            return normalizeBotName(null);
        }
        if (clean.matches("\\d+")) {
            int num = Integer.parseInt(clean);
            if (clean.length() < 3) {
                return String.format("bot%03d", num);
            }
            return "bot" + clean;
        }
        String safe = clean.replaceAll("[^a-z0-9_]", "");
        if (safe.isEmpty()) safe = "001";
        String res = "bot" + safe;
        return res.length() > 16 ? res.substring(0, 16) : res;
    }

    public static PixBotPlayer spawnBot(ServerPlayer creator, String rawId) {
        if (creator == null) return null;
        ServerLevel level = (ServerLevel) creator.level();
        MinecraftServer server = level.getServer();
        currentServer = server;

        String botName = normalizeBotName(rawId);
        if (BOTS.containsKey(botName)) {
            deleteBot(botName);
        }

        UUID botUuid = UUID.nameUUIDFromBytes(("PixBot:" + botName + ":" + System.nanoTime()).getBytes(StandardCharsets.UTF_8));
        GameProfile profile = PixBotSkinManager.createBotProfile(botUuid, botName);

        PixBotPlayer bot = new PixBotPlayer(
            server, level, profile,
            creator.getUUID(), creator.getName().getString(),
            defaultDifficulty
        );

        double yawRad = Math.toRadians(creator.getYRot());
        double spawnX = creator.getX() - Math.sin(yawRad) * 2.5;
        double spawnY = creator.getY();
        double spawnZ = creator.getZ() + Math.cos(yawRad) * 2.5;
        float faceCreatorYaw = creator.getYRot() + 180.0f;

        bot.setPos(spawnX, spawnY, spawnZ);
        bot.setYRot(faceCreatorYaw);
        bot.setYHeadRot(faceCreatorYaw);
        bot.setYBodyRot(faceCreatorYaw);
        bot.setXRot(0.0f);

        // Holt automatisch alles vom Ersteller (Ruestung, Offhand & Inventar/Hotbar)
        PixBotEquipment.copyFromCreator(bot, creator);

        ClientboundPlayerInfoUpdatePacket infoPkt = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.<ServerPlayer>of(bot));
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!(sp instanceof PixBotPlayer) && sp.connection != null) {
                sp.connection.send(infoPkt);
            }
        }

        level.addNewPlayer(bot);
        BOTS.put(botName, bot);
        return bot;
    }

    public static boolean deleteBot(String rawId) {
        String key = normalizeBotName(rawId);
        PixBotPlayer bot = BOTS.remove(key);
        if (bot == null) return false;
        despawnBotEntity(bot);
        return true;
    }

    public static int deleteBotsForPlayer(ServerPlayer requester) {
        List<String> toRemove = new ArrayList<>();
        if (requester != null) {
            for (Map.Entry<String, PixBotPlayer> e : BOTS.entrySet()) {
                if (requester.getUUID().equals(e.getValue().getCreatorUuid())) {
                    toRemove.add(e.getKey());
                }
            }
        }
        if (toRemove.isEmpty()) {
            toRemove.addAll(BOTS.keySet());
        }
        int count = 0;
        for (String key : toRemove) {
            PixBotPlayer bot = BOTS.remove(key);
            if (bot != null) {
                despawnBotEntity(bot);
                count++;
            }
        }
        return count;
    }

    public static int deleteAllBots() {
        int count = BOTS.size();
        for (PixBotPlayer bot : new ArrayList<>(BOTS.values())) {
            despawnBotEntity(bot);
        }
        BOTS.clear();
        return count;
    }

    public static void removeBotAfterDeath(PixBotPlayer bot) {
        if (bot == null) return;
        String key = bot.getName().getString().toLowerCase(Locale.ROOT);
        BOTS.remove(key);
        despawnBotEntity(bot);
    }

    private static void despawnBotEntity(PixBotPlayer bot) {
        try {
            bot.cleanupPlacedLiquids();
            ServerLevel lvl = bot.getBotLevel();
            MinecraftServer server = lvl.getServer();
            lvl.removePlayerImmediately(bot, Entity.RemovalReason.DISCARDED);
            if (server != null) {
                ClientboundPlayerInfoRemovePacket remPkt = new ClientboundPlayerInfoRemovePacket(List.of(bot.getUUID()));
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    if (!(sp instanceof PixBotPlayer) && sp.connection != null) {
                        sp.connection.send(remPkt);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static PixBotPlayer getBot(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        return BOTS.get(normalizeBotName(rawId));
    }

    public static Collection<PixBotPlayer> getAllBots() {
        return BOTS.values();
    }

    public static List<PixBotPlayer> resolveTargetBots(String optionalBotId) {
        if (optionalBotId != null && !optionalBotId.isBlank() && !optionalBotId.equalsIgnoreCase("all")) {
            PixBotPlayer single = getBot(optionalBotId);
            return single != null ? List.of(single) : List.of();
        }
        return new ArrayList<>(BOTS.values());
    }

    public static void tickAll(MinecraftServer server) {
        currentServer = server;
        if (BOTS.isEmpty()) return;
        for (PixBotPlayer bot : new ArrayList<>(BOTS.values())) {
            if (!bot.isAlive() || bot.isRemoved()) {
                removeBotAfterDeath(bot);
                continue;
            }
            bot.tickBotFull(server);
        }
    }

    public static void onPlayerJoin(ServerPlayer joining) {
        if (joining == null || joining instanceof PixBotPlayer || BOTS.isEmpty()) return;
        if (joining.connection != null) {
            joining.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(new ArrayList<ServerPlayer>(BOTS.values())));
        }
    }

    public static void clearAll() {
        deleteAllBots();
        currentServer = null;
    }

    public static void refreshSkinsOnActiveBots() {
        MinecraftServer server = currentServer;
        if (server == null || BOTS.isEmpty()) return;
        server.execute(() -> {
            List<PixBotPlayer> snapshot = new ArrayList<>(BOTS.values());
            for (PixBotPlayer old : snapshot) {
                if (!old.isAlive() || old.isRemoved()) continue;
                String name = old.getName().getString();
                ServerLevel lvl = old.getBotLevel();
                double x = old.getX(), y = old.getY(), z = old.getZ();
                float yaw = old.getYRot(), pitch = old.getXRot();
                PixBotPlayer.Difficulty diff = old.getDifficulty();
                String lootLbl = old.getLootTierLabel();
                boolean fightOn = old.isFightEnabled();
                String forced = old.getForcedTargetName();
                float hp = old.getHealth();

                ItemStack[] invCopy = new ItemStack[36];
                for (int i = 0; i < 36; i++) invCopy[i] = old.getInventory().getItem(i).copy();
                ItemStack head = old.getItemBySlot(EquipmentSlot.HEAD).copy();
                ItemStack chest = old.getItemBySlot(EquipmentSlot.CHEST).copy();
                ItemStack legs = old.getItemBySlot(EquipmentSlot.LEGS).copy();
                ItemStack feet = old.getItemBySlot(EquipmentSlot.FEET).copy();
                ItemStack off = old.getOffhandItem().copy();

                deleteBot(name);

                UUID newUuid = UUID.nameUUIDFromBytes(("PixBot:" + name + ":" + System.nanoTime()).getBytes(StandardCharsets.UTF_8));
                GameProfile newProf = PixBotSkinManager.createBotProfile(newUuid, name);
                PixBotPlayer fresh = new PixBotPlayer(server, lvl, newProf, old.getCreatorUuid(), old.getCreatorName(), diff);
                fresh.setPos(x, y, z);
                fresh.setYRot(yaw);
                fresh.setYHeadRot(yaw);
                fresh.setYBodyRot(yaw);
                fresh.setXRot(pitch);
                for (int i = 0; i < 36; i++) fresh.getInventory().setItem(i, invCopy[i]);
                fresh.setItemSlot(EquipmentSlot.HEAD, head);
                fresh.setItemSlot(EquipmentSlot.CHEST, chest);
                fresh.setItemSlot(EquipmentSlot.LEGS, legs);
                fresh.setItemSlot(EquipmentSlot.FEET, feet);
                fresh.setItemSlot(EquipmentSlot.OFFHAND, off);
                fresh.setLootTierLabel(lootLbl);
                fresh.setFightEnabled(fightOn);
                fresh.setForcedTargetName(forced);
                fresh.setHealth(Math.min(fresh.getMaxHealth(), hp));

                ClientboundPlayerInfoUpdatePacket infoPkt = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.<ServerPlayer>of(fresh));
                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                    if (!(sp instanceof PixBotPlayer) && sp.connection != null) {
                        sp.connection.send(infoPkt);
                    }
                }
                lvl.addNewPlayer(fresh);
                BOTS.put(name.toLowerCase(Locale.ROOT), fresh);
            }
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("§5[PixBot] §aBot-Skin aktualisiert (" + PixBotSkinManager.getSkinSource() + ")!"),
                false
            );
        });
    }
}
