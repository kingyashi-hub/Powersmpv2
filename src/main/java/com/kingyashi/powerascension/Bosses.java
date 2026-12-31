package com.kingyashi.powerascension;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bosses: an invisible hitbox mob carrying block displays built from the Blockbench cubes. */
final class Bosses {
    record Boss(String name, String body, String accent, String glow, int health, int damage, boolean floats, ParticleOptions particle) {}

    static final Boss[] ALL = {
        new Boss("Vorak", "obsidian", "blackstone", "shroomlight", 500, 12, false, ParticleTypes.FLAME),
        new Boss("Nyxara", "black_concrete", "black_wool", "crying_obsidian", 450, 10, true, ParticleTypes.LARGE_SMOKE),
        new Boss("Zeroth", "blue_ice", "amethyst_block", "sea_lantern", 600, 12, false, ParticleTypes.END_ROD),
        new Boss("Thalmor", "dark_prismarine", "prismarine_bricks", "sea_lantern", 550, 11, false, ParticleTypes.SPLASH),
        new Boss("Aetherion", "quartz_block", "gold_block", "glowstone", 550, 11, true, ParticleTypes.END_ROD),
        new Boss("Gravex", "netherite_block", "deepslate_tiles", "crying_obsidian", 700, 14, true, ParticleTypes.REVERSE_PORTAL),
        new Boss("Morvane", "light_blue_stained_glass", "light_blue_concrete", "sea_lantern", 450, 12, true, ParticleTypes.SOUL_FIRE_FLAME),
        new Boss("Krazul", "black_concrete", "red_concrete", "purple_stained_glass", 650, 13, false, ParticleTypes.WITCH),
        new Boss("Chronyx", "blue_concrete", "gold_block", "sea_lantern", 600, 11, true, ParticleTypes.ENCHANT),
        new Boss("Drakthul", "obsidian", "black_concrete", "crying_obsidian", 1000, 16, true, ParticleTypes.PORTAL)
    };

    private static final double SIZE = 1.8 / 16; // model pixels to blocks
    private static final String SESSION = "psm_" + System.currentTimeMillis();
    private static int runs;

    private static Boss boss;
    private static Mob body;
    private static ServerLevel level;
    private static String tag = "";
    private static boolean nightly;
    private static long lastNight = -1;
    private static ServerBossEvent bar;
    private static final List<Entity> parts = new ArrayList<>();
    private static final List<Entity> junk = new ArrayList<>();
    private static final Map<UUID, Float> damage = new HashMap<>();

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(Bosses::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> stop());
        // remove leftovers from a crash or an unloaded chunk
        ServerEntityEvents.ENTITY_LOAD.register((e, l) -> {
            if (e.getTags().contains("psm_boss") && !e.getTags().contains(tag)) junk.add(e);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((e, source, base, taken, blocked) -> {
            if (e == body && source.getEntity() instanceof ServerPlayer p) damage.merge(p.getUUID(), taken, Float::sum);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((e, source) -> {
            if (e != body) return;
            MinecraftServer server = level.getServer();
            server.getPlayerList().broadcastSystemMessage(Component.literal("§6" + boss.name() + " has been defeated!"), false);
            // the killing blow counts as taking part
            if (source.getEntity() instanceof ServerPlayer p) damage.merge(p.getUUID(), 25f, Float::sum);
            damage.forEach((id, dealt) -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p == null || dealt < 25) return;
                p.getInventory().placeItemBackInInventory(new ItemStack(Items.DIAMOND, 8));
                p.giveExperiencePoints(500);
                p.sendSystemMessage(Component.literal("§aBoss reward: 8 diamonds and 500 XP"));
            });
            stop();
        });
    }

    static String status() {
        return boss == null ? "No boss right now."
                : boss.name() + " | " + (int) body.getHealth() + "/" + boss.health() + " HP at " + body.blockPosition().toShortString();
    }

    static void stop() {
        parts.forEach(Entity::discard);
        parts.clear();
        if (body != null && body.isAlive()) body.discard();
        if (bar != null) bar.removeAllPlayers();
        damage.clear();
        boss = null; body = null; bar = null; tag = "";
    }

    /** Spawns near the given player. Returns false if a boss is active or no safe spot is found. */
    static boolean spawn(int id, ServerPlayer near, boolean night) {
        if (boss != null) return false;
        ServerLevel l = (ServerLevel) near.level();
        BlockPos pos = null;
        for (int i = 0; i < 20 && pos == null; i++) {
            double a = near.getRandom().nextDouble() * 6.283, r = 24 + near.getRandom().nextInt(16);
            BlockPos at = BlockPos.containing(near.getX() + Math.cos(a) * r, near.getY(), near.getZ() + Math.sin(a) * r);
            if (!l.hasChunkAt(at)) continue;
            BlockPos top = l.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            if (l.getFluidState(top.below()).isEmpty() && l.getBlockState(top.above(3)).isAir()) pos = top;
        }
        if (pos == null) return false;
        Mob mob = EntityType.HUSK.create(l, EntitySpawnReason.TRIGGERED);
        if (mob == null) return false;
        Boss b = ALL[id];
        tag = SESSION + "_" + (++runs);
        mob.setPos(Vec3.atBottomCenterOf(pos));
        mob.addTag("psm_boss");
        mob.addTag(tag);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        mob.setCustomName(Component.literal(b.name()));
        mob.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, -1, 0, false, false));
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(b.health());
        mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(b.damage());
        mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(48);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        mob.getAttribute(Attributes.SCALE).setBaseValue(2.2);
        mob.setHealth(b.health());
        boss = b; body = mob; level = l; nightly = night;
        l.addFreshEntity(mob);
        build(b, mob.position());
        bar = new ServerBossEvent(Component.literal(b.name()), BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_10);
        l.getServer().getPlayerList().broadcastSystemMessage(Component.literal(
                "§5§l" + b.name() + " has awakened at " + pos.toShortString() + "!"), false);
        return true;
    }

    private static void build(Boss b, Vec3 at) {
        MinecraftServer server = level.getServer();
        try (var in = Bosses.class.getResourceAsStream("/bosses.txt")) {
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                String[] s = line.trim().split(" ");
                if (!s[0].equalsIgnoreCase(b.name())) continue;
                int role = Integer.parseInt(s[1]);
                double[] v = new double[6];
                for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(s[i + 2]) * SIZE;
                // turned 180 degrees because Blockbench models face north
                String nbt = String.format(Locale.ROOT, "{block_state:{Name:\"minecraft:%s\"},transformation:{"
                        + "translation:[%.3ff,%.3ff,%.3ff],scale:[%.3ff,%.3ff,%.3ff],"
                        + "left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f]},teleport_duration:3,%sTags:[\"psm_boss\",\"%s\"]}",
                        role == 2 ? b.glow() : role == 1 ? b.accent() : b.body(),
                        -v[3], v[1], -v[5], v[3] - v[0], v[4] - v[1], v[5] - v[2],
                        role == 2 ? "brightness:{sky:15,block:15}," : "", tag);
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                        String.format(Locale.ROOT, "summon minecraft:block_display %.3f %.3f %.3f %s", at.x, at.y, at.z, nbt));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read bosses.txt", e);
        }
        parts.addAll(level.getEntitiesOfClass(Entity.class, new AABB(at, at).inflate(4),
                e -> e != body && e.getTags().contains(tag)));
    }

    private static void tick(MinecraftServer server) {
        junk.forEach(Entity::discard);
        junk.clear();
        long t = server.getTickCount();
        ServerLevel world = server.overworld();
        long time = world.getDayTime() % 24000, day = world.getDayTime() / 24000;
        boolean isNight = time >= 13000 && time < 23000;

        if (boss == null) {
            if (t % 100 != 0 || !isNight || day == lastNight) return;
            List<ServerPlayer> players = world.players().stream().filter(p -> !p.isCreative() && !p.isSpectator()).toList();
            if (players.isEmpty()) return;
            ServerPlayer p = players.get(world.getRandom().nextInt(players.size()));
            if (spawn(world.getRandom().nextInt(ALL.length), p, true)) lastNight = day;
            return;
        }
        if (body.isRemoved()) { stop(); return; }
        if (nightly && !isNight) {
            server.getPlayerList().broadcastSystemMessage(Component.literal("§7" + boss.name() + " retreats from the daylight."), false);
            stop();
            return;
        }

        Vec3 pos = body.position().add(0, boss.floats() ? 0.5 + Math.sin(t * 0.08) * 0.35 : 0, 0);
        for (Entity part : parts) {
            part.setPos(pos);
            part.setYRot(body.yBodyRot);
        }
        bar.setProgress(body.getHealth() / body.getMaxHealth());
        if (t % 20 == 0) {
            bar.removeAllPlayers();
            for (ServerPlayer p : level.players()) if (p.distanceTo(body) < 64) bar.addPlayer(p);
            Player: for (ServerPlayer p : level.players())
                if (!p.isCreative() && !p.isSpectator() && p.distanceTo(body) < 40) { body.setTarget(p); break Player; }
        }
        if (t % 5 == 0) fx(boss.particle(), body.position().add(0, 2, 0), 8, 1.2);

        // three phases: faster and stronger as health drops
        int phase = body.getHealth() > boss.health() * 0.66f ? 1 : body.getHealth() > boss.health() * 0.33f ? 2 : 3;
        if (t % (160 - phase * 30) == 0) attack(phase);
    }

    private static void fx(ParticleOptions p, Vec3 at, int count, double spread) {
        level.sendParticles(p, at.x, at.y, at.z, count, spread, spread, spread, 0.03);
    }

    private static void attack(int phase) {
        List<ServerPlayer> near = level.players().stream()
                .filter(p -> !p.isCreative() && !p.isSpectator() && p.distanceTo(body) < 24).toList();
        if (near.isEmpty()) return;
        ServerPlayer one = near.get(level.getRandom().nextInt(near.size()));
        float power = 4 + phase * 2;
        int kind = Arrays.asList(ALL).indexOf(boss);
        if (kind == 7) kind = level.getRandom().nextInt(7); // Krazul is unpredictable
        fx(ParticleTypes.EXPLOSION, body.position().add(0, 3, 0), 3, 1);
        for (ServerPlayer p : near) {
            boolean chosen = p == one;
            switch (kind) {
                case 0 -> { fx(ParticleTypes.LAVA, p.position(), 30, 0.8); hurt(p, power); p.igniteForSeconds(3); }
                case 1 -> { // Nyxara steps behind her victim
                    if (chosen) { Vec3 back = p.position().subtract(p.getLookAngle().multiply(3, 0, 3)); body.teleportTo(back.x, p.getY(), back.z); }
                    effect(p, MobEffects.DARKNESS, 80); hurt(p, power * 0.7f);
                }
                case 2 -> { for (double y = 0; y < 3; y += 0.4) fx(ParticleTypes.END_ROD, p.position().add(0, y, 0), 4, 0.2); hurt(p, power); }
                case 3 -> { fx(ParticleTypes.SPLASH, p.position(), 100, 1.5); hurt(p, power * 0.7f); push(p, p.position().subtract(body.position()).normalize().scale(1.5).add(0, 0.5, 0)); }
                case 4 -> { for (double y = 0; y < 8; y += 0.5) fx(ParticleTypes.END_ROD, p.position().add(0, y, 0), 3, 0.1); hurt(p, power); effect(p, MobEffects.GLOWING, 100); }
                case 5 -> { push(p, body.position().subtract(p.position()).normalize().scale(1.4).add(0, 0.3, 0)); hurt(p, power * 0.7f); }
                case 6 -> { fx(ParticleTypes.SOUL, p.position().add(0, 1, 0), 20, 0.5); hurt(p, power); effect(p, MobEffects.WITHER, 80); body.heal(8); }
                case 8 -> { effect(p, MobEffects.SLOWNESS, 100); effect(p, MobEffects.MINING_FATIGUE, 100); hurt(p, power * 0.7f); }
                default -> { // Drakthul energy wave
                    Vec3 d = p.position().subtract(body.position());
                    for (int i = 1; i <= 10; i++) fx(ParticleTypes.WITCH, body.position().add(d.scale(i / 10.0)).add(0, 1.5, 0), 8, 0.3);
                    hurt(p, power * (phase == 3 ? 1.6f : 1)); push(p, new Vec3(0, 0.7, 0));
                }
            }
        }
    }

    private static void hurt(ServerPlayer p, float amount) { p.hurtServer(level, level.damageSources().mobAttack(body), amount); }

    private static void effect(ServerPlayer p, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> e, int ticks) {
        p.addEffect(new MobEffectInstance(e, ticks, 1));
    }

    private static void push(ServerPlayer p, Vec3 v) {
        p.setDeltaMovement(v);
        p.hurtMarked = true;
    }
}
