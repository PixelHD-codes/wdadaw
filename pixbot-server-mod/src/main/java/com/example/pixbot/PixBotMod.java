package com.example.pixbot;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public class PixBotMod implements ModInitializer {
    public static final String MOD_ID = "pixbot";

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            PixBotManager.setServer(server);
            PixBotSkinManager.initAsync(PixBotManager::refreshSkinsOnActiveBots);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> PixBotManager.clearAll());
        ServerTickEvents.END_SERVER_TICK.register(PixBotManager::tickAll);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> PixBotManager.onPlayerJoin(handler.getPlayer()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        // 1. /add bot [001] -> spawnt bot001 & holt alles vom Ersteller
        dispatcher.register(
            Commands.literal("add")
                .then(Commands.literal("bot")
                    .executes(ctx -> handleAddBot(ctx.getSource(), null))
                    .then(Commands.argument("id", StringArgumentType.word())
                        .executes(ctx -> handleAddBot(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                    )
                )
        );

        // 2. /delete [001|bot001|all]
        dispatcher.register(
            Commands.literal("delete")
                .executes(ctx -> handleDeleteBot(ctx.getSource(), null))
                .then(Commands.argument("id", StringArgumentType.word())
                    .executes(ctx -> handleDeleteBot(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                )
        );

        // 3. /px bot ...
        LiteralArgumentBuilder<CommandSourceStack> botNode = Commands.literal("bot")
            .executes(ctx -> handleHelp(ctx.getSource()));

        // /px bot easy|normal|hard|good|god|pro|ultra [botId]
        for (String diffCmd : new String[]{"easy", "normal", "hard", "good", "god", "pro", "ultra"}) {
            botNode.then(Commands.literal(diffCmd)
                .executes(ctx -> handleDifficulty(ctx.getSource(), diffCmd, null))
                .then(Commands.argument("botId", StringArgumentType.word())
                    .executes(ctx -> handleDifficulty(ctx.getSource(), diffCmd, StringArgumentType.getString(ctx, "botId")))
                )
            );
        }

        // /px bot give lood|loot basic|good|op|copy|creator [botId]
        LiteralArgumentBuilder<CommandSourceStack> giveNode = Commands.literal("give");
        for (String lootWord : new String[]{"lood", "loot"}) {
            LiteralArgumentBuilder<CommandSourceStack> lootNode = Commands.literal(lootWord);
            for (String tier : new String[]{"basic", "good", "op", "copy", "creator"}) {
                lootNode.then(Commands.literal(tier)
                    .executes(ctx -> handleGiveLoot(ctx.getSource(), tier, null))
                    .then(Commands.argument("botId", StringArgumentType.word())
                        .executes(ctx -> handleGiveLoot(ctx.getSource(), tier, StringArgumentType.getString(ctx, "botId")))
                    )
                );
            }
            giveNode.then(lootNode);
        }
        botNode.then(giveNode);

        // /px bot add|spawn [id]
        for (String spawnAlias : new String[]{"add", "spawn"}) {
            botNode.then(Commands.literal(spawnAlias)
                .executes(ctx -> handleAddBot(ctx.getSource(), null))
                .then(Commands.argument("id", StringArgumentType.word())
                    .executes(ctx -> handleAddBot(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
                )
            );
        }

        // /px bot delete [id|all]
        botNode.then(Commands.literal("delete")
            .executes(ctx -> handleDeleteBot(ctx.getSource(), null))
            .then(Commands.argument("id", StringArgumentType.word())
                .executes(ctx -> handleDeleteBot(ctx.getSource(), StringArgumentType.getString(ctx, "id")))
            )
        );

        // /px bot copy [botId]
        botNode.then(Commands.literal("copy")
            .executes(ctx -> handleGiveLoot(ctx.getSource(), "copy", null))
            .then(Commands.argument("botId", StringArgumentType.word())
                .executes(ctx -> handleGiveLoot(ctx.getSource(), "copy", StringArgumentType.getString(ctx, "botId")))
            )
        );

        // /px bot fight on|off
        botNode.then(Commands.literal("fight")
            .then(Commands.literal("on").executes(ctx -> handleFightToggle(ctx.getSource(), true)))
            .then(Commands.literal("off").executes(ctx -> handleFightToggle(ctx.getSource(), false)))
        );

        // /px bot target <all|Spielername>
        botNode.then(Commands.literal("target")
            .then(Commands.literal("all").executes(ctx -> handleTarget(ctx.getSource(), "")))
            .then(Commands.argument("playerName", StringArgumentType.word())
                .executes(ctx -> handleTarget(ctx.getSource(), StringArgumentType.getString(ctx, "playerName")))
            )
        );

        // /px bot tp [botId]
        botNode.then(Commands.literal("tp")
            .executes(ctx -> handleTp(ctx.getSource(), null))
            .then(Commands.argument("botId", StringArgumentType.word())
                .executes(ctx -> handleTp(ctx.getSource(), StringArgumentType.getString(ctx, "botId")))
            )
        );

        // /px bot skin <reset|Spielername> & /px bot skin raw <value> <signature>
        botNode.then(Commands.literal("skin")
            .then(Commands.literal("reset").executes(ctx -> handleSkinReset(ctx.getSource())))
            .then(Commands.literal("raw")
                .then(Commands.argument("value", StringArgumentType.word())
                    .then(Commands.argument("signature", StringArgumentType.word())
                        .executes(ctx -> handleSkinRaw(
                            ctx.getSource(),
                            StringArgumentType.getString(ctx, "value"),
                            StringArgumentType.getString(ctx, "signature")
                        ))
                    )
                )
            )
            .then(Commands.argument("playerName", StringArgumentType.word())
                .executes(ctx -> handleSkinPlayer(ctx.getSource(), StringArgumentType.getString(ctx, "playerName")))
            )
        );

        botNode.then(Commands.literal("list").executes(ctx -> handleList(ctx.getSource())));
        botNode.then(Commands.literal("help").executes(ctx -> handleHelp(ctx.getSource())));

        dispatcher.register(Commands.literal("px").then(botNode));
    }

    private static int handleAddBot(CommandSourceStack source, String rawId) {
        ServerPlayer creator = source.getPlayer();
        if (creator == null) {
            source.sendFailure(Component.literal("§cDieser Befehl muss von einem Spieler ausgefuehrt werden."));
            return 0;
        }
        PixBotPlayer bot = PixBotManager.spawnBot(creator, rawId);
        if (bot == null) {
            source.sendFailure(Component.literal("§cBot konnte nicht gespawnt werden."));
            return 0;
        }
        String skinHint = PixBotSkinManager.hasSignedSkin()
            ? "§aSkin aktiv (" + PixBotSkinManager.getSkinSource() + ")"
            : "§eSkin laedt im Hintergrund...";
        source.sendSuccess(() -> Component.literal(
            "§5[PixBot] §a§l" + bot.getName().getString() + " §agespawnt! "
                + "§7(Stufe: " + bot.getDifficulty().color + bot.getDifficulty().label
                + " §7| Loot: §b" + bot.getLootTierLabel()
                + " §7| " + skinHint + "§7)\n"
                + "§7• Fuer Pix Client Jagd: §d/hunt on " + bot.getName().getString()
        ), false);
        return 1;
    }

    private static int handleDeleteBot(CommandSourceStack source, String rawId) {
        if (rawId == null || rawId.isBlank()) {
            int removed = PixBotManager.deleteBotsForPlayer(source.getPlayer());
            if (removed == 0) {
                source.sendFailure(Component.literal("§5[PixBot] §eEs sind aktuell keine Bots aktiv."));
                return 0;
            }
            source.sendSuccess(() -> Component.literal("§5[PixBot] §c" + removed + " Bot(s) geloescht."), false);
            return removed;
        }
        if (rawId.equalsIgnoreCase("all") || rawId.equalsIgnoreCase("alle")) {
            int removed = PixBotManager.deleteAllBots();
            source.sendSuccess(() -> Component.literal("§5[PixBot] §cAlle " + removed + " Bot(s) geloescht."), false);
            return removed;
        }
        String name = PixBotManager.normalizeBotName(rawId);
        if (PixBotManager.deleteBot(name)) {
            source.sendSuccess(() -> Component.literal("§5[PixBot] §c" + name + " §7wurde geloescht."), false);
            return 1;
        }
        source.sendFailure(Component.literal("§5[PixBot] §cBot '" + name + "' nicht gefunden."));
        return 0;
    }

    private static int handleDifficulty(CommandSourceStack source, String diffStr, String optionalBotId) {
        PixBotPlayer.Difficulty diff = PixBotPlayer.Difficulty.parse(diffStr);
        if (diff == null) {
            source.sendFailure(Component.literal("§5[PixBot] §cUnbekannte Stufe! Nutze: easy, normal, hard oder good."));
            return 0;
        }
        PixBotManager.setDefaultDifficulty(diff);
        List<PixBotPlayer> targets = PixBotManager.resolveTargetBots(optionalBotId);
        for (PixBotPlayer bot : targets) {
            bot.setDifficulty(diff);
        }
        String suffix = targets.isEmpty()
            ? " §7(Standard fuer neue Bots gespeichert)"
            : " §7(" + targets.size() + " Bot(s) aktualisiert)";
        source.sendSuccess(() -> Component.literal(
            "§5[PixBot] §7Schwierigkeit gesetzt auf " + diff.color + diff.label + suffix
        ), false);
        return 1;
    }

    private static int handleGiveLoot(CommandSourceStack source, String tier, String optionalBotId) {
        List<PixBotPlayer> targets = PixBotManager.resolveTargetBots(optionalBotId);
        if (targets.isEmpty()) {
            source.sendFailure(Component.literal("§5[PixBot] §eKein aktiver Bot gefunden! Erstelle erst einen mit §f/add bot 001"));
            return 0;
        }
        int updated = 0;
        for (PixBotPlayer bot : targets) {
            if (tier.equalsIgnoreCase("copy") || tier.equalsIgnoreCase("creator")) {
                ServerPlayer creator = source.getServer().getPlayerList().getPlayer(bot.getCreatorUuid());
                if (creator == null) creator = source.getPlayer();
                if (creator != null) {
                    PixBotEquipment.copyFromCreator(bot, creator);
                    updated++;
                }
            } else if (PixBotEquipment.applyLootPreset(bot, tier)) {
                updated++;
            }
        }
        final int count = updated;
        source.sendSuccess(() -> Component.literal(
            "§5[PixBot] §bLoot '" + tier.toUpperCase() + "' §aan " + count + " Bot(s) vergeben!"
        ), false);
        return count;
    }

    private static int handleFightToggle(CommandSourceStack source, boolean on) {
        int count = 0;
        for (PixBotPlayer bot : PixBotManager.getAllBots()) {
            bot.setFightEnabled(on);
            count++;
        }
        final int c = count;
        source.sendSuccess(() -> Component.literal(
            "§5[PixBot] §7Full Self Fighting fuer " + c + " Bot(s): " + (on ? "§a§lAN" : "§c§lPAUSIERT")
        ), false);
        return 1;
    }

    private static int handleTarget(CommandSourceStack source, String playerName) {
        for (PixBotPlayer bot : PixBotManager.getAllBots()) {
            bot.setForcedTargetName(playerName);
        }
        String info = playerName.isEmpty() ? "§eAlle Spieler" : ("§c" + playerName);
        source.sendSuccess(() -> Component.literal("§5[PixBot] §7Bot-Kampfziel gesetzt auf: " + info), false);
        return 1;
    }

    private static int handleTp(CommandSourceStack source, String optionalBotId) {
        ServerPlayer sp = source.getPlayer();
        if (sp == null) return 0;
        List<PixBotPlayer> targets = PixBotManager.resolveTargetBots(optionalBotId);
        if (targets.isEmpty()) {
            source.sendFailure(Component.literal("§5[PixBot] §eKein Bot zum Teleportieren gefunden."));
            return 0;
        }
        for (PixBotPlayer bot : targets) {
            bot.setPos(sp.getX() + 2.0, sp.getY(), sp.getZ());
        }
        source.sendSuccess(() -> Component.literal("§5[PixBot] §a" + targets.size() + " Bot(s) zu dir teleportiert."), false);
        return 1;
    }

    private static int handleSkinReset(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("§5[PixBot] §eLade eingebetteten Test-Subject-003 Skin..."), false);
        PixBotSkinManager.resetToEmbeddedSkinAsync(ok -> {
            if (ok) {
                PixBotManager.refreshSkinsOnActiveBots();
            } else {
                source.getServer().execute(() -> source.sendFailure(Component.literal(
                    "§5[PixBot] §cMineSkin-Upload aktuell limitiert. Nutze §f/px bot skin <Spielername> §coder §f/px bot skin raw <value> <signature>"
                )));
            }
        });
        return 1;
    }

    private static int handleSkinPlayer(CommandSourceStack source, String playerName) {
        source.sendSuccess(() -> Component.literal("§5[PixBot] §eLade Mojang-Skin von §f" + playerName + "§e..."), false);
        PixBotSkinManager.fetchPlayerSkinAsync(playerName, ok -> {
            if (ok) {
                PixBotManager.refreshSkinsOnActiveBots();
            } else {
                source.getServer().execute(() -> source.sendFailure(Component.literal(
                    "§5[PixBot] §cKonnte keinen Skin fuer '" + playerName + "' laden."
                )));
            }
        });
        return 1;
    }

    private static int handleSkinRaw(CommandSourceStack source, String value, String signature) {
        PixBotSkinManager.setRawSkin(value, signature, "custom-raw");
        PixBotManager.refreshSkinsOnActiveBots();
        source.sendSuccess(() -> Component.literal("§5[PixBot] §aSignierter Skin gespeichert & auf alle Bots angewendet!"), false);
        return 1;
    }

    private static int handleList(CommandSourceStack source) {
        if (PixBotManager.getAllBots().isEmpty()) {
            source.sendSuccess(() -> Component.literal("§5[PixBot] §7Keine aktiven Bots. Starte einen mit §f/add bot 001"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal("§5§l=== AKTIVE PIXBOTS ==="), false);
        for (PixBotPlayer bot : PixBotManager.getAllBots()) {
            source.sendSuccess(() -> Component.literal(
                "§7• §f" + bot.getName().getString()
                    + " §7| HP: §c" + String.format("%.1f", bot.getHealth())
                    + " §7| Stufe: " + bot.getDifficulty().color + bot.getDifficulty().label
                    + " §7| Loot: §b" + bot.getLootTierLabel()
                    + " §7| Ersteller: §e" + bot.getCreatorName()
            ), false);
        }
        return 1;
    }

    private static int handleHelp(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal(
            "§5§l=== PIXBOT SERVER MOD BEFEHLE ===\n"
                + "§b/add bot 001 §7— Spawnt §fbot001 §7& holt alles vom Ersteller\n"
                + "§b/delete [001|all] §7— Loescht Bot(s)\n"
                + "§b/px bot easy|normal|hard|good §7— PvP-Staerke einstellen\n"
                + "§b/px bot give lood basic|good|op|copy §7— Loot-Kit vergeben\n"
                + "§b/px bot fight on|off §7— Kampf pausieren / starten\n"
                + "§b/px bot target <all|Name> §7— Ziel festlegen\n"
                + "§b/px bot list | tp | skin <Name|reset>\n"
                + "§7• Kompatibel mit Pix Client: §d/hunt on bot001"
        ), false);
        return 1;
    }
}
