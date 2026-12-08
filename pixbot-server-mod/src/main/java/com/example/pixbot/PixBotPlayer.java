package com.example.pixbot;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Echter ServerPlayer-PvP-Bot ("bot001", "bot002", ...):
 * - Wird von allen Clients & vom Pix-Client /hunt System automatisch als echter Spieler erkannt!
 * - Kaempft per Full-Self-Fighting-AI (4 Stufen: easy, normal, hard, good/pro).
 */
public class PixBotPlayer extends ServerPlayer {
    public enum Difficulty {
        EASY("EASY", "§a", 0.28f, 3.2f, 2.50, 2.95, 10, 0.00f, false, false, false, false, 8.0f),
        NORMAL("NORMAL", "§e", 0.56f, 1.4f, 2.65, 2.98, 4, 0.35f, true, false, false, false, 11.0f),
        HARD("HARD", "§6", 0.78f, 0.5f, 2.72, 3.00, 1, 0.75f, true, true, true, true, 13.0f),
        GOOD("GOOD (PRO)", "§c§l", 0.94f, 0.1f, 2.78, 3.02, 0, 1.00f, true, true, true, true, 14.0f);

        public final String label;
        public final String color;
        public final float aimSmooth;
        public final float aimJitter;
        public final double idealFar;
        public final double attackReach;
        public final int extraHitDelay;
        public final float critChance;
        public final boolean useShieldBreak;
        public final boolean useOffhandShield;
        public final boolean useTraps;
        public final boolean useTotemSwap;
        public final float healThreshold;

        Difficulty(
            String label, String color, float aimSmooth, float aimJitter,
            double idealFar, double attackReach, int extraHitDelay, float critChance,
            boolean useShieldBreak, boolean useOffhandShield, boolean useTraps,
            boolean useTotemSwap, float healThreshold
        ) {
            this.label = label;
            this.color = color;
            this.aimSmooth = aimSmooth;
            this.aimJitter = aimJitter;
            this.idealFar = idealFar;
            this.attackReach = attackReach;
            this.extraHitDelay = extraHitDelay;
            this.critChance = critChance;
            this.useShieldBreak = useShieldBreak;
            this.useOffhandShield = useOffhandShield;
            this.useTraps = useTraps;
            this.useTotemSwap = useTotemSwap;
            this.healThreshold = healThreshold;
        }

        public static Difficulty parse(String raw) {
            if (raw == null) return null;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "easy", "leicht" -> EASY;
                case "normal", "medium", "mittel" -> NORMAL;
                case "hard", "schwer" -> HARD;
                case "good", "god", "pro", "profi", "ultra", "insane" -> GOOD;
                default -> null;
            };
        }
    }

    private final ServerLevel botLevel;
    private final UUID creatorUuid;
    private final String creatorName;
    private Difficulty difficulty;
    private String lootTierLabel = "BASIC";
    private boolean fightEnabled = true;
    private String forcedTargetName = "";

    private int spawnGraceTicks = 30;
    private int strafeDir = 1;
    private int strafeTimer = 0;
    private int wTapTicks = 0;
    private int sTapTicks = 0;
    private int attackCooldownTicks = 0;
    private int restoreSlotAfterAxe = -1;

    private int eatTicks = 0;
    private int eatSlot = -1;
    private int eatPrevSlot = 0;

    private BlockPos placedWaterPos = null;
    private int waterPickupTimer = 0;

    private BlockPos placedLavaPos = null;
    private int lavaPickupTimer = 0;
    private int lavaCooldown = 0;
    private int cobwebCooldown = 0;
    private int pathBreakCooldown = 0;

    private static Method cachedSwingMethod = null;
    private static Object cachedSwingAnim = null;
    private static int cachedSwingArity = -1;
    private static boolean swingResolved = false;

    public PixBotPlayer(
        MinecraftServer server,
        ServerLevel level,
        GameProfile profile,
        UUID creatorUuid,
        String creatorName,
        Difficulty initialDiff
    ) {
        super(server, level, profile, ClientInformation.createDefault());
        this.botLevel = level;
        this.creatorUuid = creatorUuid;
        this.creatorName = creatorName != null ? creatorName : "Server";
        this.difficulty = initialDiff != null ? initialDiff : Difficulty.NORMAL;

        DummyConnection dummyConn = new DummyConnection(PacketFlow.SERVERBOUND);
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        this.connection = new DummyPacketListener(server, dummyConn, this, cookie);

        try {
            this.setGameMode(GameType.SURVIVAL);
        } catch (Exception ignored) {
        }
        this.setHealth(this.getMaxHealth());
        this.getFoodData().setFoodLevel(20);
        this.setInvulnerable(false);
    }

    public ServerLevel getBotLevel() {
        return botLevel;
    }

    public UUID getCreatorUuid() {
        return creatorUuid;
    }

    public String getCreatorName() {
        return creatorName;
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(Difficulty diff) {
        if (diff != null) this.difficulty = diff;
    }

    public String getLootTierLabel() {
        return lootTierLabel;
    }

    public void setLootTierLabel(String label) {
        this.lootTierLabel = label;
    }

    public boolean isFightEnabled() {
        return fightEnabled;
    }

    public void setFightEnabled(boolean enabled) {
        this.fightEnabled = enabled;
        if (!enabled) {
            stopBlockingShield();
            eatTicks = 0;
        }
    }

    public void setForcedTargetName(String name) {
        this.forcedTargetName = name == null ? "" : name.trim();
    }

    public String getForcedTargetName() {
        return forcedTargetName;
    }

    @Override
    public void die(DamageSource cause) {
        cleanupPlacedLiquids();
        stopBlockingShield();

        String killer = "Umgebung";
        if (cause != null && cause.getEntity() != null) {
            killer = cause.getEntity().getName().getString();
        }
        MinecraftServer srv = this.botLevel.getServer();
        if (srv != null) {
            srv.getPlayerList().broadcastSystemMessage(
                Component.literal("§5[PixBot] §e" + this.getName().getString()
                    + " §7(" + this.difficulty.color + this.difficulty.label + "§7) wurde von §a" + killer + " §7besiegt!"),
                false
            );
        }
        this.getInventory().clearContent();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            this.setItemSlot(slot, ItemStack.EMPTY);
        }
        PixBotManager.removeBotAfterDeath(this);
    }

    public void cleanupPlacedLiquids() {
        if (placedWaterPos != null) {
            if (botLevel.getBlockState(placedWaterPos).getBlock() == Blocks.WATER) {
                botLevel.setBlockAndUpdate(placedWaterPos, Blocks.AIR.defaultBlockState());
            }
            placedWaterPos = null;
        }
        if (placedLavaPos != null) {
            if (botLevel.getBlockState(placedLavaPos).getBlock() == Blocks.LAVA) {
                botLevel.setBlockAndUpdate(placedLavaPos, Blocks.AIR.defaultBlockState());
            }
            placedLavaPos = null;
        }
    }

    public void selectBestWeaponSlot() {
        int sw = findSwordSlot();
        if (sw >= 0) {
            this.getInventory().setSelectedSlot(sw);
            return;
        }
        int ax = findAxeSlot();
        if (ax >= 0) {
            this.getInventory().setSelectedSlot(ax);
        }
    }

    public void tickBotFull(MinecraftServer server) {
        if (!this.isAlive() || this.isRemoved()) return;

        if (spawnGraceTicks > 0) spawnGraceTicks--;
        if (attackCooldownTicks > 0) attackCooldownTicks--;
        if (lavaCooldown > 0) lavaCooldown--;
        if (cobwebCooldown > 0) cobwebCooldown--;
        if (pathBreakCooldown > 0) pathBreakCooldown--;

        if (restoreSlotAfterAxe >= 0) {
            this.getInventory().setSelectedSlot(restoreSlotAfterAxe);
            restoreSlotAfterAxe = -1;
        }

        tickPlacedLiquids();

        if (difficulty.useTotemSwap && this.getHealth() <= 6.5f && !this.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            int totemSlot = findItemSlot(Items.TOTEM_OF_UNDYING);
            if (totemSlot >= 0) {
                ItemStack oldOff = this.getOffhandItem().copy();
                ItemStack tot = this.getInventory().getItem(totemSlot);
                this.setItemSlot(EquipmentSlot.OFFHAND, tot.split(1));
                if (!oldOff.isEmpty()) {
                    if (tot.isEmpty()) {
                        this.getInventory().setItem(totemSlot, oldOff);
                    } else {
                        this.getInventory().add(oldOff);
                    }
                }
            }
        }

        double moveForward = 0.0;
        double moveStrafe = 0.0;
        boolean wantJump = false;
        boolean wantSprint = false;

        handleWaterSelfDefense();

        Player target = (fightEnabled && spawnGraceTicks <= 0) ? findBestTarget() : null;
        boolean healing = tickAutoHeal();

        if (target == null) {
            stopBlockingShield();
            ServerPlayer creator = server.getPlayerList().getPlayer(creatorUuid);
            if (creator != null && creator.isAlive() && creator.level() == this.botLevel && creator.distanceTo(this) <= 18.0) {
                aimSmoothAt(creator, 0.25f, 0.0f);
            }
        } else if (healing) {
            stopBlockingShield();
            aimSmoothAt(target, difficulty.aimSmooth * 0.7f, difficulty.aimJitter);
            double boxDist = getHitboxDistance(target);
            moveForward = boxDist < 5.0 ? -0.85 : 0.0;
            moveStrafe = strafeDir * 0.75;
            wantJump = this.horizontalCollision && this.onGround();
        } else {
            double boxDist = getHitboxDistance(target);
            aimSmoothAt(target, difficulty.aimSmooth, difficulty.aimJitter);

            if (boxDist > 2.9 && pathBreakCooldown <= 0) {
                tryBreakSoftObstacle();
            }

            if (difficulty.useTraps && boxDist >= 2.2 && boxDist <= 4.3) {
                tryPlaceTraps(target);
            }

            if (this.hurtTime >= 8 && boxDist < 2.05) {
                strafeDir = (strafeDir == 0) ? (ThreadLocalRandom.current().nextBoolean() ? 1 : -1) : -strafeDir;
                sTapTicks = (difficulty == Difficulty.GOOD) ? 2 : 1;
            }

            strafeTimer--;
            if (strafeTimer <= 0) {
                if (difficulty == Difficulty.GOOD || difficulty == Difficulty.HARD) {
                    Vec3 tVel = target.getDeltaMovement();
                    double yawRad = Math.toRadians(this.getYRot());
                    double rightX = -Math.cos(yawRad);
                    double rightZ = -Math.sin(yawRad);
                    double lateral = tVel.x * rightX + tVel.z * rightZ;
                    if (Math.abs(lateral) > 0.04) {
                        strafeDir = lateral > 0 ? -1 : 1;
                    } else {
                        int roll = ThreadLocalRandom.current().nextInt(5);
                        strafeDir = (roll == 0) ? 0 : (roll <= 2 ? -1 : 1);
                    }
                    strafeTimer = ThreadLocalRandom.current().nextInt(6, 12);
                } else if (difficulty == Difficulty.NORMAL) {
                    int roll = ThreadLocalRandom.current().nextInt(3);
                    strafeDir = (roll == 0) ? 0 : (roll == 1 ? -1 : 1);
                    strafeTimer = ThreadLocalRandom.current().nextInt(10, 18);
                } else {
                    strafeDir = 0;
                    strafeTimer = 16;
                }
            }

            boolean targetRetreating = isTargetRetreating(target);
            double idealNear = 1.75;

            if (sTapTicks > 0) {
                sTapTicks--;
                moveForward = -1.0;
                wantSprint = false;
            } else if (wTapTicks > 0) {
                wTapTicks--;
                moveForward = 0.0;
                wantSprint = false;
            } else if (boxDist > difficulty.idealFar || targetRetreating) {
                moveForward = 1.0;
                wantSprint = true;
            } else if (boxDist < idealNear) {
                moveForward = -0.85;
                wantSprint = false;
            } else {
                moveForward = boxDist > 2.08 ? 1.0 : 0.0;
                wantSprint = moveForward > 0.0;
            }

            if (boxDist <= 2.75 && strafeDir != 0 && !targetRetreating && difficulty != Difficulty.EASY) {
                moveStrafe = strafeDir * 0.92;
            }

            float charge = this.getAttackStrengthScale(0.0f);
            boolean targetHasAxe = target.getMainHandItem().is(ItemTags.AXES);
            if (difficulty.useOffhandShield && this.getOffhandItem().is(Items.SHIELD) && !targetHasAxe) {
                boolean shouldBlock = boxDist <= 3.3 && charge < 0.48f && isTargetFacingUs(target) && target.hurtTime <= 4;
                if (shouldBlock) {
                    startBlockingShield();
                } else {
                    stopBlockingShield();
                }
            } else {
                stopBlockingShield();
            }

            boolean obstacleAhead = this.horizontalCollision && this.onGround();
            boolean critJump = this.onGround()
                && !this.isBlocking()
                && !targetRetreating
                && boxDist <= 2.65 && boxDist >= 1.60
                && charge >= 0.62f && charge <= 0.86f
                && !target.isBlocking()
                && difficulty.critChance > 0.0f
                && (difficulty.critChance >= 0.99f || ThreadLocalRandom.current().nextFloat() < difficulty.critChance);
            wantJump = obstacleAhead || critJump || this.isInWater();

            if (boxDist <= difficulty.attackReach) {
                if (this.isBlocking() && (charge >= 0.52f || target.isBlocking())) {
                    stopBlockingShield();
                }

                if (difficulty.useShieldBreak && target.isBlocking()) {
                    int axeSlot = findAxeSlot();
                    if (axeSlot >= 0 && attackCooldownTicks <= 0) {
                        int cur = this.getInventory().getSelectedSlot();
                        if (cur != axeSlot) {
                            restoreSlotAfterAxe = cur;
                            this.getInventory().setSelectedSlot(axeSlot);
                        }
                        this.attack(target);
                        swingMainHand(this);
                        attackCooldownTicks = (difficulty == Difficulty.GOOD) ? 0 : 2;
                    }
                } else {
                    int swordSlot = findSwordSlot();
                    if (swordSlot >= 0 && this.getInventory().getSelectedSlot() != swordSlot) {
                        this.getInventory().setSelectedSlot(swordSlot);
                    }

                    boolean canHitHurt = (difficulty == Difficulty.EASY) || target.hurtTime <= 2;
                    boolean isFallingCrit = !this.onGround() && this.getDeltaMovement().y < -0.04 && !this.isInWater() && !this.onClimbable();
                    float minCharge = (difficulty == Difficulty.GOOD) ? (isFallingCrit ? 0.88f : 0.93f) : 0.92f;

                    if (attackCooldownTicks <= 0 && canHitHurt && charge >= minCharge) {
                        boolean waitForFall = (difficulty == Difficulty.HARD || difficulty == Difficulty.GOOD)
                            && !this.onGround()
                            && this.getDeltaMovement().y > 0.02 && this.getDeltaMovement().y < 0.24
                            && boxDist <= 2.60 && !targetRetreating;
                        if (!waitForFall) {
                            if (isFallingCrit && this.isSprinting()) {
                                this.setSprinting(false);
                            }
                            this.attack(target);
                            swingMainHand(this);
                            if (difficulty != Difficulty.EASY && !isFallingCrit && !targetRetreating) {
                                wTapTicks = 2;
                            }
                            attackCooldownTicks = difficulty.extraHitDelay;
                        }
                    }
                }
            }
        }

        tickBotPhysics(moveForward, moveStrafe, wantJump, wantSprint);

        try {
            this.doTick();
        } catch (Exception ignored) {
        }

        this.yHeadRot = this.getYRot();
        this.yBodyRot = this.getYRot();
        broadcastHeadRotation();
    }

    private void tickBotPhysics(double forward, double strafe, boolean jump, boolean sprint) {
        boolean blockedSlow = this.isUsingItem() || eatTicks > 0;
        if (blockedSlow) {
            forward *= 0.35;
            strafe *= 0.35;
            sprint = false;
        }
        this.setSprinting(sprint && forward > 0.1 && !blockedSlow);

        Block bFeet = botLevel.getBlockState(this.blockPosition()).getBlock();
        Block bHead = botLevel.getBlockState(this.blockPosition().above()).getBlock();
        boolean inWeb = (bFeet == Blocks.COBWEB || bHead == Blocks.COBWEB);

        Vec3 vel = this.getDeltaMovement();
        double vx = vel.x;
        double vy = vel.y;
        double vz = vel.z;

        double len = Math.hypot(forward, strafe);
        if (len > 1.0) {
            forward /= len;
            strafe /= len;
        }

        float yawRad = (float) Math.toRadians(this.getYRot());
        double sinY = Math.sin(yawRad);
        double cosY = Math.cos(yawRad);

        double accel = this.onGround()
            ? (this.isSprinting() ? 0.128 : 0.098)
            : (this.isSprinting() ? 0.028 : 0.021);
        if (inWeb) accel *= 0.25;
        if (this.isInWater()) accel *= 0.45;

        double moveX = (-sinY * forward) + (cosY * strafe);
        double moveZ = (cosY * forward) + (sinY * strafe);
        vx += moveX * accel;
        vz += moveZ * accel;

        if (jump) {
            if (this.isInWater()) {
                vy = Math.min(0.24, vy + 0.045);
            } else if (this.onGround()) {
                vy = 0.42;
                if (this.isSprinting() && forward > 0.2) {
                    vx += -sinY * 0.17;
                    vz += cosY * 0.17;
                }
            }
        }

        if (this.isInWater()) {
            vy = (vy - 0.02) * 0.80;
            vx *= 0.80;
            vz *= 0.80;
        } else {
            vy = (vy - 0.08) * 0.98;
        }

        if (inWeb) {
            vx *= 0.25;
            vy *= 0.05;
            vz *= 0.25;
        }

        Vec3 beforeMove = new Vec3(vx, vy, vz);
        double prevY = this.getY();
        this.move(MoverType.SELF, beforeMove);

        double movedY = this.getY() - prevY;
        if (this.onGround()) {
            if (this.fallDistance > 3.2 && !this.isInWater()) {
                float dmg = (float) (this.fallDistance - 3.0);
                if (dmg > 0.0f) {
                    this.hurtServer(this.botLevel, this.damageSources().fall(), dmg);
                }
            }
            this.fallDistance = 0.0f;
            vy = 0.0;
        } else if (movedY < 0.0) {
            this.fallDistance += (-movedY);
        }

        double drag = this.onGround() ? 0.546 : 0.91;
        vx *= drag;
        vz *= drag;
        if (Math.abs(vx) < 0.003) vx = 0.0;
        if (Math.abs(vz) < 0.003) vz = 0.0;
        this.setDeltaMovement(vx, vy, vz);
    }

    private boolean tickAutoHeal() {
        if (eatTicks > 0) {
            eatTicks--;
            if (eatSlot >= 0) {
                this.getInventory().setSelectedSlot(eatSlot);
            }
            if (eatTicks % 5 == 0) {
                playSoundSafe(this.getX(), this.getY(), this.getZ(), SoundEvents.GENERIC_EAT, 0.7f, 1.0f);
            }
            if (eatTicks == 0) {
                finishEatingItem();
            }
            return true;
        }

        if (this.getHealth() > difficulty.healThreshold) {
            return false;
        }
        int bestSlot = findBestHealSlot();
        if (bestSlot < 0) return false;

        eatPrevSlot = this.getInventory().getSelectedSlot();
        eatSlot = bestSlot;
        eatTicks = 28;
        this.getInventory().setSelectedSlot(bestSlot);
        return true;
    }

    private void finishEatingItem() {
        if (eatSlot < 0) return;
        ItemStack st = this.getInventory().getItem(eatSlot);
        if (st.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            st.shrink(1);
            this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 400, 1));
            this.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 6000, 0));
            this.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 6000, 0));
            this.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 2400, 3));
            this.heal(4.0f);
        } else if (st.is(Items.GOLDEN_APPLE)) {
            st.shrink(1);
            this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
            this.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 2400, 0));
            this.heal(4.0f);
        } else if (st.is(Items.COOKED_BEEF) || st.is(Items.COOKED_PORKCHOP) || st.is(Items.GOLDEN_CARROT) || st.is(Items.BREAD)) {
            st.shrink(1);
            this.heal(4.0f);
            this.getFoodData().setFoodLevel(20);
        }
        playSoundSafe(this.getX(), this.getY(), this.getZ(), SoundEvents.PLAYER_BURP, 0.9f, 1.0f);
        this.getInventory().setSelectedSlot(eatPrevSlot);
        eatSlot = -1;
    }

    private void handleWaterSelfDefense() {
        if (placedWaterPos != null) return;
        boolean inWeb = botLevel.getBlockState(this.blockPosition()).getBlock() == Blocks.COBWEB;
        boolean mlgDanger = !this.onGround() && this.fallDistance > 4.0f
            && !botLevel.isEmptyBlock(this.blockPosition().below(2));
        if (!this.isOnFire() && !inWeb && !mlgDanger) return;

        int waterSlot = findItemSlot(Items.WATER_BUCKET);
        if (waterSlot < 0) return;

        BlockPos pos = this.blockPosition();
        BlockState cur = botLevel.getBlockState(pos);
        if (cur.isAir() || cur.getBlock() == Blocks.COBWEB || cur.getBlock() == Blocks.FIRE) {
            if (cur.getBlock() == Blocks.COBWEB) {
                botLevel.destroyBlock(pos, false);
            }
            botLevel.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState());
            playSoundSafe(pos.getX(), pos.getY(), pos.getZ(), SoundEvents.BUCKET_EMPTY, 0.9f, 1.0f);
            this.getInventory().setItem(waterSlot, new ItemStack(Items.BUCKET));
            this.setRemainingFireTicks(0);
            this.fallDistance = 0.0f;
            placedWaterPos = pos;
            waterPickupTimer = 6;
        }
    }

    private void tryPlaceTraps(Player target) {
        BlockPos tPos = target.blockPosition();
        BlockState stateAtTarget = botLevel.getBlockState(tPos);

        if (cobwebCooldown <= 0 && stateAtTarget.isAir()) {
            int webSlot = findItemSlot(Items.COBWEB);
            if (webSlot >= 0) {
                botLevel.setBlockAndUpdate(tPos, Blocks.COBWEB.defaultBlockState());
                this.getInventory().getItem(webSlot).shrink(1);
                swingMainHand(this);
                cobwebCooldown = 90;
                return;
            }
        }

        if (lavaCooldown <= 0 && placedLavaPos == null && !target.isOnFire() && stateAtTarget.isAir()) {
            int lavaSlot = findItemSlot(Items.LAVA_BUCKET);
            if (lavaSlot >= 0) {
                botLevel.setBlockAndUpdate(tPos, Blocks.LAVA.defaultBlockState());
                playSoundSafe(tPos.getX(), tPos.getY(), tPos.getZ(), SoundEvents.BUCKET_EMPTY_LAVA, 0.9f, 1.0f);
                this.getInventory().setItem(lavaSlot, new ItemStack(Items.BUCKET));
                swingMainHand(this);
                placedLavaPos = tPos;
                lavaPickupTimer = 16;
                lavaCooldown = 120;
            }
        }
    }

    private void tickPlacedLiquids() {
        if (placedWaterPos != null) {
            waterPickupTimer--;
            if (waterPickupTimer <= 0) {
                if (botLevel.getBlockState(placedWaterPos).getBlock() == Blocks.WATER) {
                    botLevel.setBlockAndUpdate(placedWaterPos, Blocks.AIR.defaultBlockState());
                    int emptyB = findItemSlot(Items.BUCKET);
                    if (emptyB >= 0) {
                        this.getInventory().setItem(emptyB, new ItemStack(Items.WATER_BUCKET));
                    }
                }
                placedWaterPos = null;
            }
        }
        if (placedLavaPos != null) {
            lavaPickupTimer--;
            if (lavaPickupTimer <= 0) {
                if (botLevel.getBlockState(placedLavaPos).getBlock() == Blocks.LAVA) {
                    botLevel.setBlockAndUpdate(placedLavaPos, Blocks.AIR.defaultBlockState());
                    int emptyB = findItemSlot(Items.BUCKET);
                    if (emptyB >= 0) {
                        this.getInventory().setItem(emptyB, new ItemStack(Items.LAVA_BUCKET));
                    }
                }
                placedLavaPos = null;
            }
        }
    }

    private void tryBreakSoftObstacle() {
        if (!this.horizontalCollision) return;
        float yawRad = (float) Math.toRadians(this.getYRot());
        BlockPos frontFeet = BlockPos.containing(this.getX() - Math.sin(yawRad) * 0.9, this.getY(), this.getZ() + Math.cos(yawRad) * 0.9);
        for (BlockPos bp : new BlockPos[]{frontFeet.above(), frontFeet}) {
            BlockState st = botLevel.getBlockState(bp);
            if (!st.isAir() && isSoftBreakableBlock(st)) {
                botLevel.destroyBlock(bp, true, this);
                swingMainHand(this);
                pathBreakCooldown = 8;
                return;
            }
        }
    }

    private static boolean isSoftBreakableBlock(BlockState st) {
        Block b = st.getBlock();
        return st.is(BlockTags.LEAVES)
            || st.is(BlockTags.LOGS)
            || st.is(BlockTags.PLANKS)
            || st.is(BlockTags.FENCES)
            || st.is(BlockTags.FENCE_GATES)
            || b == Blocks.DIRT || b == Blocks.GRASS_BLOCK || b == Blocks.SAND || b == Blocks.COBWEB;
    }

    private void startBlockingShield() {
        if (!this.isUsingItem() && this.getOffhandItem().is(Items.SHIELD)) {
            this.startUsingItem(InteractionHand.OFF_HAND);
        }
    }

    private void stopBlockingShield() {
        if (this.isUsingItem()) {
            this.stopUsingItem();
        }
    }

    private Player findBestTarget() {
        Player best = null;
        double bestDist = 42.0;

        for (ServerPlayer sp : botLevel.players()) {
            if (sp == this || !sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            if (sp instanceof PixBotPlayer && forcedTargetName.isEmpty()) continue;
            if (!forcedTargetName.isEmpty() && !sp.getName().getString().equalsIgnoreCase(forcedTargetName)) continue;

            double d = this.distanceTo(sp);
            if (d < bestDist) {
                bestDist = d;
                best = sp;
            }
        }
        return best;
    }

    private double getHitboxDistance(LivingEntity target) {
        AABB box = target.getBoundingBox();
        double eyeX = this.getX();
        double eyeY = this.getEyeY();
        double eyeZ = this.getZ();
        double cx = Mth.clamp(eyeX, box.minX, box.maxX);
        double cy = Mth.clamp(eyeY, box.minY, box.maxY);
        double cz = Mth.clamp(eyeZ, box.minZ, box.maxZ);
        double dx = cx - eyeX;
        double dy = cy - eyeY;
        double dz = cz - eyeZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void aimSmoothAt(LivingEntity target, float smooth, float jitter) {
        AABB box = target.getBoundingBox();
        double tx = (box.minX + box.maxX) * 0.5;
        double ty = Mth.clamp(this.getEyeY() - 0.15, box.minY + target.getBbHeight() * 0.45, box.maxY - 0.12);
        double tz = (box.minZ + box.maxZ) * 0.5;

        double dx = tx - this.getX();
        double dy = ty - this.getEyeY();
        double dz = tz - this.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));

        if (jitter > 0.0f) {
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            targetYaw += (float) ((rng.nextDouble() - 0.5) * jitter * 2.0);
            targetPitch += (float) ((rng.nextDouble() - 0.5) * jitter * 1.4);
        }

        float yawDiff = Mth.wrapDegrees(targetYaw - this.getYRot());
        float pitchDiff = targetPitch - this.getXRot();
        this.setYRot(this.getYRot() + yawDiff * smooth);
        this.setXRot(Mth.clamp(this.getXRot() + pitchDiff * smooth, -90.0f, 90.0f));
    }

    private boolean isTargetFacingUs(LivingEntity target) {
        double dx = this.getX() - target.getX();
        double dz = this.getZ() - target.getZ();
        float yawToUs = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        return Math.abs(Mth.wrapDegrees(yawToUs - target.getYRot())) <= 52.0f;
    }

    private boolean isTargetRetreating(LivingEntity target) {
        double dx = target.getX() - this.getX();
        double dz = target.getZ() - this.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz < 0.25) return false;
        Vec3 tVel = target.getDeltaMovement();
        return (tVel.x * (dx / horiz) + tVel.z * (dz / horiz)) > 0.06;
    }

    private void playSoundSafe(double x, double y, double z, Object soundOrHolder, float volume, float pitch) {
        SoundEvent ev = null;
        if (soundOrHolder instanceof SoundEvent se) {
            ev = se;
        } else if (soundOrHolder instanceof Holder<?> h && h.value() instanceof SoundEvent se) {
            ev = se;
        }
        if (ev != null) {
            botLevel.playSound(null, x, y, z, ev, SoundSource.PLAYERS, volume, pitch);
        }
    }

    private void broadcastHeadRotation() {
        byte headByte = (byte) Mth.floor(this.yHeadRot * 256.0F / 360.0F);
        ClientboundRotateHeadPacket pkt = new ClientboundRotateHeadPacket(this, headByte);
        for (ServerPlayer sp : botLevel.players()) {
            if (!(sp instanceof PixBotPlayer) && sp.connection != null && sp.distanceTo(this) <= 64.0) {
                sp.connection.send(pkt);
            }
        }
    }

    private int findSwordSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack st = this.getInventory().getItem(i);
            if (!st.isEmpty() && st.is(ItemTags.SWORDS)) return i;
        }
        return -1;
    }

    private int findAxeSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack st = this.getInventory().getItem(i);
            if (!st.isEmpty() && st.is(ItemTags.AXES)) return i;
        }
        return -1;
    }

    private int findItemSlot(Item item) {
        for (int i = 0; i < 9; i++) {
            if (this.getInventory().getItem(i).is(item)) return i;
        }
        for (int i = 9; i < 36; i++) {
            if (this.getInventory().getItem(i).is(item)) return i;
        }
        return -1;
    }

    private int findBestHealSlot() {
        int opGap = findItemSlot(Items.ENCHANTED_GOLDEN_APPLE);
        if (opGap >= 0 && this.getHealth() <= 8.0f) return opGap;
        int gap = findItemSlot(Items.GOLDEN_APPLE);
        if (gap >= 0) return gap;
        if (opGap >= 0) return opGap;
        int beef = findItemSlot(Items.COOKED_BEEF);
        if (beef >= 0) return beef;
        int pork = findItemSlot(Items.COOKED_PORKCHOP);
        if (pork >= 0) return pork;
        return findItemSlot(Items.GOLDEN_CARROT);
    }

    private static Object resolveSwingAnim(Class<?> animClass) {
        try {
            Object fallback = null;
            for (Field f : animClass.getFields()) {
                if (Modifier.isStatic(f.getModifiers()) && animClass.isAssignableFrom(f.getType())) {
                    Object val = f.get(null);
                    if (val == null) continue;
                    String fn = f.getName().toUpperCase(Locale.ROOT);
                    if (fn.equals("DEFAULT") || fn.equals("WHACK")) return val;
                    if (fallback == null && !fn.equals("NONE")) fallback = val;
                }
            }
            if (fallback != null) return fallback;
            if (animClass.isEnum()) {
                Object[] cs = animClass.getEnumConstants();
                if (cs != null && cs.length > 0) {
                    for (Object c : cs) {
                        String cn = c.toString().toUpperCase(Locale.ROOT);
                        if (cn.equals("WHACK") || cn.equals("DEFAULT")) return c;
                    }
                    return cs[0];
                }
            }
            for (Constructor<?> ctor : animClass.getConstructors()) {
                Class<?>[] pts = ctor.getParameterTypes();
                if (pts.length == 2 && pts[0].isEnum() && pts[1] == int.class) {
                    Object arg = resolveSwingAnim(pts[0]);
                    if (arg != null) return ctor.newInstance(arg, 6);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void swingMainHand(ServerPlayer player) {
        if (player == null) return;
        try {
            if (!swingResolved) {
                swingResolved = true;
                for (Method m : player.getClass().getMethods()) {
                    if (!m.getName().equals("swing")) continue;
                    Class<?>[] pts = m.getParameterTypes();
                    if (pts.length == 3 && pts[0] == InteractionHand.class && pts[2] == boolean.class) {
                        Object anim = resolveSwingAnim(pts[1]);
                        if (anim != null) {
                            cachedSwingMethod = m;
                            cachedSwingAnim = anim;
                            cachedSwingArity = 3;
                            break;
                        }
                    } else if (pts.length == 1 && pts[0] == InteractionHand.class) {
                        cachedSwingMethod = m;
                        cachedSwingArity = 1;
                    } else if (pts.length == 2 && pts[0] == InteractionHand.class && pts[1] == boolean.class && cachedSwingMethod == null) {
                        cachedSwingMethod = m;
                        cachedSwingArity = 2;
                    }
                }
            }
            if (cachedSwingMethod != null) {
                if (cachedSwingArity == 3) {
                    cachedSwingMethod.invoke(player, InteractionHand.MAIN_HAND, cachedSwingAnim, false);
                } else if (cachedSwingArity == 2) {
                    cachedSwingMethod.invoke(player, InteractionHand.MAIN_HAND, false);
                } else if (cachedSwingArity == 1) {
                    cachedSwingMethod.invoke(player, InteractionHand.MAIN_HAND);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static final class DummyConnection extends Connection {
        DummyConnection(PacketFlow flow) {
            super(flow);
        }

        @Override
        public boolean isConnected() {
            return false;
        }

        @Override
        public void send(Packet<?> packet) {
        }

        @Override
        public void tick() {
            try {
                for (Field f : Connection.class.getDeclaredFields()) {
                    if (Queue.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Queue<?> q = (Queue<?>) f.get(this);
                        if (q != null && !q.isEmpty()) {
                            q.clear();
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

    }

    private static final class DummyPacketListener extends ServerGamePacketListenerImpl {
        DummyPacketListener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
            super(server, connection, player, cookie);
        }

        @Override
        public void send(Packet<?> packet) {
        }

        @Override
        public void tick() {
        }
    }
}
