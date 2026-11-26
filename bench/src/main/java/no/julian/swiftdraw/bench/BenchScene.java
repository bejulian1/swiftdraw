package no.julian.swiftdraw.bench;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

public enum BenchScene {
    SIGNS(71, 30),
    MAPS(70, 13.5),
    HALL(65, 29),
    CROWD(66, 26);

    static final long SEED = 263;
    private static final int FLOOR = 64;
    private static final BlockPos MESH_PROBE = new BlockPos(0, FLOOR, 0);
    private static final int PLACE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int EMITTERS = 12;
    static final int QUADS_PER_TICK = EMITTERS * 8;
    private static final int QUAD_LIFETIME = 60;
    private static final Identifier QUAD_SPRITE = Identifier.withDefaultNamespace("generic_1");

    private final double targetY;
    private final double cameraZ;

    BenchScene(double targetY, double cameraZ) {
        this.targetY = targetY;
        this.cameraZ = cameraZ;
    }

    static BlockPos meshProbe() {
        return MESH_PROBE;
    }

    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    Pose camera(double elapsedSeconds) {
        double phase = elapsedSeconds * Math.PI / 10;
        double x = Math.sin(phase) * Math.min(5, cameraZ * 0.25);
        double y = targetY + (this == HALL || this == CROWD ? 7 : 0);
        double z = cameraZ - (1 - Math.cos(phase)) * 0.8;
        double distance = Math.hypot(x, z);
        return new Pose(x, y, z, (float) Math.toDegrees(Math.atan2(x, -z)),
                (float) Math.toDegrees(Math.atan2(y - targetY, distance)));
    }

    record Fixture(List<BlockPos> blockEntities, List<Integer> entities, List<MapId> maps,
                   Map<String, Integer> counts) {
        Fixture {
            blockEntities = List.copyOf(blockEntities);
            entities = List.copyOf(entities);
            maps = List.copyOf(maps);
            counts = Map.copyOf(counts);
        }

        boolean received(ClientLevel level) {
            for (BlockPos pos : blockEntities) {
                if (level.getBlockEntity(pos) == null) {
                    return false;
                }
            }
            for (int id : entities) {
                if (level.getEntity(id) == null) {
                    return false;
                }
            }
            for (MapId id : maps) {
                MapItemSavedData map = level.getMapData(id);
                if (map == null || !map.getDecorations().iterator().hasNext()) {
                    return false;
                }
            }
            if (counts.containsKey("scoreboardRows")) {
                var board = level.getScoreboard();
                var sidebar = board.getDisplayObjective(DisplaySlot.SIDEBAR);
                return sidebar != null && board.listPlayerScores(sidebar).size() == counts.get("scoreboardRows");
            }
            return true;
        }

        void fixVisualAnimation(ClientLevel level) {
            for (BlockPos pos : blockEntities) {
                if (level.getBlockEntity(pos) instanceof EnchantingTableBlockEntity book) {
                    book.time = 263;
                    book.oFlip = book.flip = 0.3F;
                    book.oOpen = book.open = 0.8F;
                    book.oRot = book.rot = 0;
                }
            }
            if (counts.containsKey("mobs")) {
                for (int i = 0; i < entities.size(); i++) {
                    Mob mob = (Mob) Objects.requireNonNull(level.getEntity(entities.get(i)));
                    mob.snapTo(i % 15 * 2 - 14, FLOOR + 1, 12 - i / 15 * 2, 0, 0);
                    mob.yBodyRot = mob.yBodyRotO = 0;
                    mob.yHeadRot = mob.yHeadRotO = 0;
                    mob.walkAnimation.stop();
                    mob.tickCount = 263;
                }
            }
        }
    }

    Fixture stage(ServerPlayer player) {
        ServerLevel level = player.level();
        level.getGameRules().set(GameRules.ADVANCE_TIME, false, level.getServer());
        level.getGameRules().set(GameRules.ADVANCE_WEATHER, false, level.getServer());
        level.getGameRules().set(GameRules.SPAWN_MOBS, false, level.getServer());
        level.getGameRules().set(GameRules.RANDOM_TICK_SPEED, 0, level.getServer());
        level.getServer().setWeatherParameters(1_000_000, 0, false, false);
        var clock = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
        level.clockManager().setTotalTicks(clock, 6000);
        level.clockManager().setPaused(clock, true);

        for (int z = -29; z <= 38; z++) {
            for (int x = -25; x <= 25; x++) {
                Block block = (x % 8 == 0 || z % 8 == 0) ? Blocks.POLISHED_ANDESITE : Blocks.SMOOTH_STONE;
                place(level, new BlockPos(x, FLOOR, z), block.defaultBlockState());
            }
        }
        Pose pose = camera(0);
        player.teleportTo(level, pose.x(), FLOOR + 1, pose.z(), java.util.Set.of(),
                pose.yaw(), pose.pitch(), true);

        List<BlockPos> blockEntities = new ArrayList<>();
        List<Integer> entities = new ArrayList<>();
        List<MapId> maps = new ArrayList<>();
        Map<String, Integer> counts = switch (this) {
            case SIGNS -> signs(level, blockEntities);
            case MAPS -> maps(level, player, entities, maps);
            case HALL -> hall(level, blockEntities);
            case CROWD -> crowd(level, entities);
        };
        return new Fixture(blockEntities, entities, maps, counts);
    }

    private static Map<String, Integer> signs(ServerLevel level, List<BlockPos> positions) {
        for (int panel = 0; panel < 4; panel++) {
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 20; col++) {
                    int x = col + (panel % 2 == 0 ? -21 : 2);
                    int y = FLOOR + 2 + row * 2 + 7 * (panel / 2);
                    BlockPos pos = new BlockPos(x, y, 0);
                    BlockState state = switch (panel) {
                        case 0 -> Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 0);
                        case 1 -> Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.SOUTH);
                        case 2 -> Blocks.OAK_HANGING_SIGN.defaultBlockState().setValue(CeilingHangingSignBlock.ROTATION, 0);
                        default -> Blocks.OAK_WALL_HANGING_SIGN.defaultBlockState().setValue(WallHangingSignBlock.FACING, Direction.SOUTH);
                    };
                    BlockPos support = switch (panel) {
                        case 0 -> pos.below();
                        case 1 -> pos.north();
                        case 2 -> pos.above();
                        default -> pos.west();
                    };
                    if (panel != 3 || col == 0) {
                        place(level, support, Blocks.OAK_PLANKS.defaultBlockState());
                    }
                    place(level, pos, state);
                    SignBlockEntity sign = (SignBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
                    int id = panel * 60 + row * 20 + col;
                    sign.setText(signText(id, false), SignTextSlot.FRONT);
                    sign.setText(signText(id, true), SignTextSlot.BACK);
                    positions.add(pos);
                }
            }
        }

        var board = level.getScoreboard();
        var objective = board.addObjective("swiftdraw", ObjectiveCriteria.DUMMY,
                Component.literal("SwiftDraw signs").withStyle(ChatFormatting.AQUA),
                ObjectiveCriteria.RenderType.INTEGER, false, null);
        for (int i = 1; i <= 15; i++) {
            board.getOrCreatePlayerScore(ScoreHolder.forNameOnly(String.format(Locale.ROOT, "Line %02d", i)),
                    objective).set(16 - i);
        }
        board.setDisplayObjective(DisplaySlot.SIDEBAR, objective);
        return Map.of("signs", positions.size(), "scoreboardRows", 15);
    }

    private static SignText signText(int id, boolean back) {
        List<Component> lines = List.of(
                Component.literal(String.format(Locale.ROOT, "%s-%03d", back ? "B" : "F", id)).withStyle(ChatFormatting.BOLD),
                Component.literal("Aurora").withStyle(ChatFormatting.AQUA, ChatFormatting.ITALIC),
                Component.literal("עברית").withStyle(ChatFormatting.YELLOW),
                Component.literal("Vulkan").withStyle(ChatFormatting.UNDERLINE));
        DyeColor[] dyes = {DyeColor.BLACK, DyeColor.LIME, DyeColor.RED, DyeColor.BLUE};
        return new SignText(lines, lines, dyes[id % dyes.length], true);
    }

    private static Map<String, Integer> maps(ServerLevel level, ServerPlayer player, List<Integer> entities,
                                            List<MapId> maps) {
        for (int row = 0; row < 10; row++) {
            for (int col = 0; col < 12; col++) {
                int index = row * 12 + col;
                BlockPos pos = new BlockPos(col - 6, FLOOR + 1 + row, 0);
                place(level, pos.north(), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
                ItemStack stack = MapItem.create(level, 128 * index, 0, (byte) 0, false, false);
                MapId id = Objects.requireNonNull(stack.get(DataComponents.MAP_ID));
                MapItemSavedData data = Objects.requireNonNull(MapItem.getSavedData(id, level));

                byte[] colors = new byte[128 * 128];
                for (int y = 0; y < 128; y++) {
                    for (int x = 0; x < 128; x++) {
                        int color = 1 + (index * 5 + (x / 16) * 3 + (y / 16) * 7) % 51;
                        if (x < 3 || y < 3 || x >= 125 || y >= 125 || x == 64 || y == 64) {
                            color = 8 + index % 12;
                        }
                        byte value = (byte) (color * 4 + ((x ^ y) & 3));
                        colors[x + y * 128] = value;
                        data.setColor(x, y, value);
                    }
                }

                ItemFrame frame = new ItemFrame(level, pos, Direction.SOUTH);
                frame.setItem(stack, false);
                if (!level.addFreshEntity(frame)) {
                    throw new IllegalStateException("Unable to spawn map frame " + index);
                }
                entities.add(frame.getId());
                maps.add(id);
                List<MapDecoration> decorations = markers(index, 0);
                // Subsequent item-frame tracking packets use this same decoration list.
                data.addClientSideDecorations(decorations);
                player.connection.send(new ClientboundMapItemDataPacket(id, (byte) 0, false,
                        Optional.of(decorations),
                        Optional.of(new MapItemSavedData.MapPatch(0, 0, 128, 128, colors))));
            }
        }
        return Map.of("frames", entities.size(), "distinctMaps", maps.size());
    }

    static void moveMarkers(ServerPlayer player, Fixture fixture, int update) {
        for (int slot = 0; slot < 12; slot++) {
            int index = ((update - 1) * 12 + slot) % fixture.maps().size();
            MapId id = fixture.maps().get(index);
            List<MapDecoration> decorations = markers(index, update);
            Objects.requireNonNull(MapItem.getSavedData(id, player.level())).addClientSideDecorations(decorations);
            player.connection.send(new ClientboundMapItemDataPacket(id, (byte) 0, false,
                    Optional.of(decorations), Optional.empty()));
        }
    }

    static boolean markersReceived(ClientLevel level, Fixture fixture, int update) {
        for (int slot = 0; slot < 12; slot++) {
            int index = ((update - 1) * 12 + slot) % fixture.maps().size();
            MapItemSavedData map = level.getMapData(fixture.maps().get(index));
            if (map == null || !markers(index, update).equals(
                    java.util.stream.StreamSupport.stream(map.getDecorations().spliterator(), false).toList())) {
                return false;
            }
        }
        return true;
    }

    private static List<MapDecoration> markers(int index, int update) {
        return List.of(new MapDecoration(MapDecorationTypes.TARGET_X,
                        (byte) (-65 + Math.floorMod(index * 13 + update * 7, 130)), (byte) -40, (byte) 0,
                        Optional.of(Component.literal("M" + index))),
                new MapDecoration(MapDecorationTypes.RED_BANNER, (byte) 54, (byte) 58, (byte) 0, Optional.empty()));
    }

    private static Map<String, Integer> hall(ServerLevel level, List<BlockPos> positions) {
        for (int row = 0; row < 10; row++) {
            for (int col = 0; col < 16; col++) {
                BlockPos pos = new BlockPos(col * 2 - 15, FLOOR + 1, 16 - row * 3);
                place(level, pos, Blocks.CHEST.defaultBlockState());
                positions.add(pos);
            }
        }
        var patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        DyeColor[] colors = DyeColor.values();
        for (int side = 0; side < 2; side++) {
            for (int i = 0; i < 16; i++) {
                BlockPos pos = new BlockPos(i * 2 - 15, FLOOR + 1 + side * 2, -16);
                if (side == 1) {
                    place(level, pos.below(), Blocks.STONE_BRICKS.defaultBlockState());
                }
                DyeColor base = colors[i];
                place(level, pos, Blocks.BANNER.pick(base).defaultBlockState());
                BannerBlockEntity banner = (BannerBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
                ItemStack item = new ItemStack(Blocks.BANNER.pick(base));
                item.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers.Builder()
                        .add(patterns.getOrThrow(BannerPatterns.CROSS), colors[(i + 5) % colors.length])
                        .add(patterns.getOrThrow(BannerPatterns.BORDER), colors[(i + 9 + side) % colors.length])
                        .build());
                banner.applyComponentsFromItemStack(item);
                banner.setChanged();
                level.sendBlockUpdated(pos, banner.getBlockState(), banner.getBlockState(), PLACE);
                positions.add(pos);
            }
        }
        for (int i = 0; i < 16; i++) {
            BlockPos pos = new BlockPos(i * 2 - 15, FLOOR + 1, 20);
            place(level, pos, Blocks.ENCHANTING_TABLE.defaultBlockState());
            positions.add(pos);
        }
        return Map.of("chests", 160, "banners", 32, "enchantingTables", 16);
    }

    private static Map<String, Integer> crowd(ServerLevel level, List<Integer> entities) {
        for (int row = 0; row < 12; row++) {
            for (int col = 0; col < 15; col++) {
                int index = row * 15 + col;
                Mob mob = Objects.requireNonNull(EntityTypes.HUSK.create(level, EntitySpawnReason.COMMAND));
                mob.snapTo(col * 2 - 14, FLOOR + 1, 12 - row * 2, 0, 0);
                mob.setNoAi(true);
                mob.setSilent(true);
                mob.setPersistenceRequired();
                mob.setCustomName(Component.literal(String.format(Locale.ROOT, "Guard %03d", index))
                        .withStyle(index % 2 == 0 ? ChatFormatting.AQUA : ChatFormatting.GOLD));
                mob.setCustomNameVisible(true);
                mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.CHAINMAIL_LEGGINGS));
                mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.GOLDEN_BOOTS));
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                if (!level.addFreshEntity(mob)) {
                    throw new IllegalStateException("Unable to spawn guard " + index);
                }
                entities.add(mob.getId());
            }
        }
        return Map.of("mobs", entities.size(), "emitters", EMITTERS,
                "quadsPerTick", QUADS_PER_TICK, "quadLifetimeTicks", QUAD_LIFETIME);
    }

    static void emitQuads(Minecraft client, Random random, boolean stationary) {
        TextureAtlasSprite sprite = client.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES)
                .getSprite(QUAD_SPRITE);
        for (int emitter = 0; emitter < EMITTERS; emitter++) {
            double x = (emitter % 6 - 2.5) * 4;
            double z = 9 - (emitter / 6) * 9;
            for (int i = 0; i < 8; i++) {
                client.particleEngine.add(new BenchQuad(client.level, sprite, x, z, random, stationary, emitter < 3));
            }
        }
    }

    private static void place(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, PLACE);
        if (!level.getBlockState(pos).equals(state)) {
            throw new IllegalStateException("Fixture did not place " + state + " at " + pos);
        }
    }

    private static final class BenchQuad extends SingleQuadParticle {
        private final Layer layer;
        private final boolean stationary;

        BenchQuad(ClientLevel level, TextureAtlasSprite sprite, double x, double z, Random random,
                  boolean stationary, boolean opaque) {
            super(level, x + (random.nextDouble() - 0.5) * 3, FLOOR + 1.2 + random.nextDouble() * 7,
                    z + (random.nextDouble() - 0.5) * 3, sprite);
            this.layer = opaque ? Layer.OPAQUE : Layer.TRANSLUCENT;
            this.stationary = stationary;
            hasPhysics = false;
            gravity = 0;
            friction = 1;
            lifetime = QUAD_LIFETIME;
            quadSize = 0.09F + 0.32F * random.nextFloat();
            xo = this.x;
            yo = y;
            zo = this.z;
            xd = (random.nextDouble() - 0.5) * 0.08;
            yd = 0.014 + random.nextDouble() * 0.04;
            zd = (random.nextDouble() - 0.5) * 0.08;
            roll = oRoll = random.nextFloat() * 6.28F;
            setColor(0.4F + 0.6F * random.nextFloat(), 0.35F + random.nextFloat() * 0.65F, 1);
            setAlpha(opaque ? 1 : 0.55F);
        }

        @Override
        protected Layer getLayer() {
            return layer;
        }

        @Override
        public void tick() {
            if (!stationary) {
                super.tick();
            }
        }
    }
}
