package com.example.pixbot;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;


/**
 * Kopiert Ausruestung & Hotbar-Items vom Bot-Ersteller ("ueber den der den bot erstellt alles holen")
 * und bietet die 3 PvP-Loot-Presets: basic, good, op.
 */
public final class PixBotEquipment {
    private PixBotEquipment() {}

    public static boolean copyFromCreator(PixBotPlayer bot, ServerPlayer creator) {
        if (bot == null || creator == null) return false;
        bot.getInventory().clearContent();

        boolean copiedAnything = false;

        for (EquipmentSlot slot : new EquipmentSlot[]{
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        }) {
            ItemStack st = creator.getItemBySlot(slot);
            if (!st.isEmpty()) {
                bot.setItemSlot(slot, st.copy());
                copiedAnything = true;
            } else {
                bot.setItemSlot(slot, ItemStack.EMPTY);
            }
        }

        ItemStack off = creator.getOffhandItem();
        if (!off.isEmpty()) {
            bot.setItemSlot(EquipmentSlot.OFFHAND, off.copy());
            copiedAnything = true;
        } else {
            bot.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        }

        for (int i = 0; i < 36; i++) {
            ItemStack st = creator.getInventory().getItem(i);
            if (!st.isEmpty()) {
                bot.getInventory().setItem(i, st.copy());
                copiedAnything = true;
            }
        }

        if (!copiedAnything) {
            applyLootPreset(bot, "basic");
            return false;
        }

        bot.selectBestWeaponSlot();
        bot.setLootTierLabel("Kopie (" + creator.getName().getString() + ")");
        bot.setHealth(bot.getMaxHealth());
        bot.getFoodData().setFoodLevel(20);
        return true;
    }

    public static boolean applyLootPreset(PixBotPlayer bot, String rawTier) {
        if (bot == null || rawTier == null) return false;
        String tier = rawTier.trim().toLowerCase();
        ServerLevel level = bot.getBotLevel();

        bot.getInventory().clearContent();
        bot.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        bot.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        bot.setItemSlot(EquipmentSlot.LEGS, ItemStack.EMPTY);
        bot.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        bot.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

        switch (tier) {
            case "basic" -> {
                bot.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                bot.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                bot.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
                bot.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
                bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));

                bot.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD));
                bot.getInventory().setItem(1, new ItemStack(Items.IRON_AXE));
                bot.getInventory().setItem(2, new ItemStack(Items.GOLDEN_APPLE, 4));
                bot.getInventory().setItem(3, new ItemStack(Items.COOKED_BEEF, 16));
                bot.getInventory().setItem(4, new ItemStack(Items.WATER_BUCKET));
                bot.setLootTierLabel("BASIC");
            }
            case "good" -> {
                ItemStack helm = new ItemStack(Items.DIAMOND_HELMET);
                ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
                ItemStack legs = new ItemStack(Items.DIAMOND_LEGGINGS);
                ItemStack boots = new ItemStack(Items.DIAMOND_BOOTS);
                enchant(level, helm, Enchantments.PROTECTION, 2);
                enchant(level, chest, Enchantments.PROTECTION, 2);
                enchant(level, legs, Enchantments.PROTECTION, 2);
                enchant(level, boots, Enchantments.PROTECTION, 2);

                bot.setItemSlot(EquipmentSlot.HEAD, helm);
                bot.setItemSlot(EquipmentSlot.CHEST, chest);
                bot.setItemSlot(EquipmentSlot.LEGS, legs);
                bot.setItemSlot(EquipmentSlot.FEET, boots);
                bot.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));

                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                enchant(level, sword, Enchantments.SHARPNESS, 3);
                ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
                enchant(level, axe, Enchantments.SHARPNESS, 2);

                bot.getInventory().setItem(0, sword);
                bot.getInventory().setItem(1, axe);
                bot.getInventory().setItem(2, new ItemStack(Items.GOLDEN_APPLE, 16));
                bot.getInventory().setItem(3, new ItemStack(Items.WATER_BUCKET));
                bot.getInventory().setItem(4, new ItemStack(Items.LAVA_BUCKET));
                bot.getInventory().setItem(5, new ItemStack(Items.COBWEB, 8));
                bot.setLootTierLabel("GOOD");
            }
            case "op" -> {
                ItemStack helm = new ItemStack(Items.NETHERITE_HELMET);
                ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
                ItemStack legs = new ItemStack(Items.NETHERITE_LEGGINGS);
                ItemStack boots = new ItemStack(Items.NETHERITE_BOOTS);
                for (ItemStack armor : new ItemStack[]{helm, chest, legs, boots}) {
                    enchant(level, armor, Enchantments.PROTECTION, 4);
                    enchant(level, armor, Enchantments.UNBREAKING, 3);
                }

                ItemStack shield = new ItemStack(Items.SHIELD);
                enchant(level, shield, Enchantments.UNBREAKING, 3);

                bot.setItemSlot(EquipmentSlot.HEAD, helm);
                bot.setItemSlot(EquipmentSlot.CHEST, chest);
                bot.setItemSlot(EquipmentSlot.LEGS, legs);
                bot.setItemSlot(EquipmentSlot.FEET, boots);
                bot.setItemSlot(EquipmentSlot.OFFHAND, shield);

                ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
                enchant(level, sword, Enchantments.SHARPNESS, 5);
                enchant(level, sword, Enchantments.FIRE_ASPECT, 2);
                enchant(level, sword, Enchantments.SWEEPING_EDGE, 3);
                enchant(level, sword, Enchantments.UNBREAKING, 3);

                ItemStack axe = new ItemStack(Items.NETHERITE_AXE);
                enchant(level, axe, Enchantments.SHARPNESS, 5);
                enchant(level, axe, Enchantments.EFFICIENCY, 5);
                enchant(level, axe, Enchantments.UNBREAKING, 3);

                bot.getInventory().setItem(0, sword);
                bot.getInventory().setItem(1, axe);
                bot.getInventory().setItem(2, new ItemStack(Items.GOLDEN_APPLE, 32));
                bot.getInventory().setItem(3, new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 4));
                bot.getInventory().setItem(4, new ItemStack(Items.WATER_BUCKET));
                bot.getInventory().setItem(5, new ItemStack(Items.LAVA_BUCKET));
                bot.getInventory().setItem(6, new ItemStack(Items.COBWEB, 16));
                bot.getInventory().setItem(7, new ItemStack(Items.TOTEM_OF_UNDYING, 2));
                bot.setLootTierLabel("OP");
            }
            default -> {
                return false;
            }
        }

        bot.getInventory().setSelectedSlot(0);
        bot.setHealth(bot.getMaxHealth());
        bot.getFoodData().setFoodLevel(20);
        return true;
    }

    private static void enchant(ServerLevel level, ItemStack stack, ResourceKey<Enchantment> key, int lvl) {
        try {
            var lookup = level.registryAccess().lookup(Registries.ENCHANTMENT);
            if (lookup.isPresent()) {
                var holder = lookup.get().get(key);
                holder.ifPresent(h -> stack.enchant(h, lvl));
            }
        } catch (Exception ignored) {
        }
    }
}
