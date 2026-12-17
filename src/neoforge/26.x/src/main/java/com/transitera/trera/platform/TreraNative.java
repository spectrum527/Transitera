package com.transitera.trera.platform;

import com.machinera.mhera.power.NativeEnergy;
import com.transitera.trera.core.FeInput;

import com.transitera.trera.api.TransiteraApi;
import com.transitera.trera.api.catalog.LogisticsUpgradeSpec;
import com.transitera.trera.blockentity.CargoStationBlockEntity;
import com.transitera.trera.blockentity.CommBaseStationBlockEntity;
import com.transitera.trera.blockentity.SmartPortBlockEntity;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.core.UpgradeSummary;
import com.transitera.trera.item.OperationTerminalItem;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.TagKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.HandlerThread;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.WorldlyContainerWrapper;
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/**
 * NeoForge 26.x (26.1.2 & 26.2) version-specific native API shims.
 */
public final class TreraNative {

    /** Common NeoForge wrench item tag ({@code #c:tools/wrench}). */
    public static final TagKey<Item> TAG_C_TOOLS_WRENCH = itemTag("c", "tools/wrench");

    /** Plural fallback wrench item tag ({@code #c:tools/wrenches}). */
    public static final TagKey<Item> TAG_C_TOOLS_WRENCHES = itemTag("c", "tools/wrenches");

    /** Legacy/alias common wrench item tag ({@code #c:wrenches}). */
    public static final TagKey<Item> TAG_C_WRENCHES = itemTag("c", "wrenches");

    /** Optional Transitera item tag extending the single-use battery slot ({@code #trera:single_use_batteries}). */
    public static final TagKey<Item> TAG_SINGLE_USE_BATTERIES =
            itemTag(LogisticsConstants.MOD_ID, "single_use_batteries");

    /** Common relocation-protection block tag ({@code #c:relocation_not_supported}). */
    public static final TagKey<Block> TAG_C_RELOCATION_NOT_SUPPORTED =
            blockTag("c", "relocation_not_supported");

    private TreraNative() {
    }

    /** Creates an item {@link TagKey} for the given namespace and path. */
    public static TagKey<Item> itemTag(String namespace, String path) {
        return TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(namespace, path));
    }

    /** Creates a block {@link TagKey} for the given namespace and path. */
    public static TagKey<Block> blockTag(String namespace, String path) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(namespace, path));
    }

    /** Creates a fluid {@link TagKey} from a qualified tag string (with or without leading {@code '#'}). */
    public static TagKey<Fluid> fluidTag(String rawTagId) {
        if (rawTagId == null || rawTagId.isBlank()) {
            return null;
        }
        String norm = (rawTagId.startsWith("#") ? rawTagId.substring(1) : rawTagId).trim().toLowerCase(Locale.ROOT);
        Identifier loc = Identifier.tryParse(norm);
        return loc == null ? null : TagKey.create(Registries.FLUID, loc);
    }

    /** Creates an item {@link TagKey} from a qualified tag string (with or without leading {@code '#'}). */
    public static TagKey<Item> itemTagKey(String rawTagId) {
        if (rawTagId == null || rawTagId.isBlank()) {
            return null;
        }
        String norm = (rawTagId.startsWith("#") ? rawTagId.substring(1) : rawTagId).trim().toLowerCase(Locale.ROOT);
        Identifier loc = Identifier.tryParse(norm);
        return loc == null ? null : TagKey.create(Registries.ITEM, loc);
    }

    /** Returns {@code true} if {@code stack} matches the given qualified item tag ID. */
    public static boolean itemHasTag(ItemStack stack, String tagId) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        TagKey<Item> key = itemTagKey(tagId);
        return key != null && stack.is(key);
    }

    /** Returns {@code true} if {@code itemId} matches the given qualified item tag ID. */
    public static boolean itemIdHasTag(String itemId, String tagId) {
        Optional<Item> itemOpt = findItem(itemId);
        if (itemOpt.isEmpty()) {
            return false;
        }
        TagKey<Item> key = itemTagKey(tagId);
        return key != null && itemOpt.get().builtInRegistryHolder().is(key);
    }

    /** Resolves the first non-air item ID belonging to {@code tagId}, if any. */
    public static Optional<String> findFirstItemIdForTag(String tagId) {
        TagKey<Item> key = itemTagKey(tagId);
        if (key == null) {
            return Optional.empty();
        }
        for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(key)) {
            Item item = holder.value();
            if (item != null && item != Items.AIR) {
                Identifier rl = BuiltInRegistries.ITEM.getKey(item);
                if (rl != null) {
                    return Optional.of(rl.toString());
                }
            }
        }
        return Optional.empty();
    }

    /** Returns the canonical qualified registry ID of a block state's block. */
    public static String blockId(BlockState state) {
        if (state == null) {
            return "";
        }
        Identifier key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key == null ? "" : key.toString();
    }

    /** Returns the canonical qualified registry ID of a fluid state, or empty if empty. */
    public static String fluidId(FluidState fluidState) {
        if (fluidState == null || fluidState.isEmpty()) {
            return "";
        }
        Identifier key = BuiltInRegistries.FLUID.getKey(fluidState.getType());
        return key == null ? "" : key.toString();
    }

    /** Returns {@code true} if {@code fluidState} belongs to the qualified fluid tag {@code tagId}. */
    public static boolean fluidHasTag(FluidState fluidState, String tagId) {
        if (fluidState == null || fluidState.isEmpty()) {
            return false;
        }
        TagKey<Fluid> key = fluidTag(tagId);
        return key != null && fluidState.is(key);
    }

    /** Returns {@code true} if {@code stack} is a supported disposable battery fuel item. */
    public static boolean isSingleUseBattery(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return TransiteraApi.batteryFuels().isBatteryFuel(itemId(stack), (id, tag) -> itemHasTag(stack, tag))
                || stack.is(TAG_SINGLE_USE_BATTERIES);
    }

    /** Returns the battery credit equivalent of one item of {@code stack}, or {@code 0} if unsupported. */
    public static int batteryFuelCreditsPerItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        int credits = TransiteraApi.batteryFuels()
                .batteryEquivalentOf(itemId(stack), (id, tag) -> itemHasTag(stack, tag));
        if (credits > 0) {
            return credits;
        }
        return stack.is(TAG_SINGLE_USE_BATTERIES) ? 1 : 0;
    }

    /** Resolves the canonical upgrade key (exact item ID or matching {@code #tag} spec) for {@code stack}. */
    public static String resolveUpgradeKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        String id = itemId(stack);
        if (UpgradeSummary.isSupportedUpgrade(id)) {
            return id;
        }
        for (LogisticsUpgradeSpec spec : TransiteraApi.upgrades().all()) {
            if (spec.isTag() && itemHasTag(stack, spec.itemId())) {
                return spec.itemId();
            }
        }
        return id;
    }

    /** Returns {@code true} if {@code stack} matches any registered exact or tag-based machine upgrade. */
    public static boolean isSupportedUpgrade(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String id = itemId(stack);
        if (UpgradeSummary.isSupportedUpgrade(id)) {
            return true;
        }
        for (LogisticsUpgradeSpec spec : TransiteraApi.upgrades().all()) {
            if (spec.isTag() && itemHasTag(stack, spec.itemId())) {
                return true;
            }
        }
        return false;
    }

    /** Returns {@code true} if {@code source} has gamemaster/OP permissions. */
    public static boolean hasOpPermission(CommandSourceStack source) {
        return source != null && source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /**
     * Returns {@code true} if {@code stack} is a third-party wrench ({@code #c:tools/wrench},
     * {@code #c:tools/wrenches}, or {@code #c:wrenches}), excluding Machinera's own wrench items so
     * Machinera's {@code WrenchTarget} never double-triggers.
     */
    public static boolean isThirdPartyWrench(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String id = itemId(stack);
        if (id.startsWith(LogisticsConstants.MHERA_MOD_ID + ":")) {
            return false;
        }
        return stack.is(TAG_C_TOOLS_WRENCH)
                || stack.is(TAG_C_TOOLS_WRENCHES)
                || stack.is(TAG_C_WRENCHES);
    }

    /** Damages a damageable wrench item by 1 point when used in survival mode. */
    public static void damageWrenchItem(ItemStack stack, Player player, InteractionHand hand) {
        if (player != null && !player.isCreative() && stack.isDamageableItem()) {
            EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            stack.hurtAndBreak(1, player, slot);
        }
    }

    /** Returns the canonical qualified registry ID of the given stack's item. */
    public static String itemId(ItemStack stack) {
        if (stack.isEmpty()) {
            return "";
        }
        Identifier key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    /** Looks up a registered item by qualified ID. */
    public static Optional<Item> findItem(String qualifiedId) {
        if (qualifiedId == null || qualifiedId.isEmpty()) {
            return Optional.empty();
        }
        return BuiltInRegistries.ITEM.getOptional(Identifier.parse(qualifiedId));
    }

    /** Creates an ItemStack from a qualified item ID and count, or empty if absent. */
    public static ItemStack stack(String qualifiedId, int count) {
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        return findItem(qualifiedId).map(item -> new ItemStack(item, count)).orElse(ItemStack.EMPTY);
    }

    /** Returns the namespaced dimension ID string of a ServerLevel. */
    public static String dimensionId(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    /** Returns {@code true} if the level is client-side. */
    public static boolean isClientSide(Level level) {
        return level.isClientSide();
    }

    /** Sends an actionbar (overlay) message to a player. */
    public static void sendActionBar(Player player, Component message) {
        player.sendOverlayMessage(message);
    }

    /** Returns a mutable copy of the stack's {@code DataComponents.CUSTOM_DATA} tag (empty if absent). */
    public static CompoundTag copyCustomData(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    /** Updates the stack's {@code DataComponents.CUSTOM_DATA} tag in place. */
    public static void updateCustomData(ItemStack stack, Consumer<CompoundTag> updater) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, updater);
    }

    /** Registers a block on NeoForge 26.x (attaching ResourceKey ID automatically). */
    public static <T extends Block> DeferredBlock<T> registerBlock(
            DeferredRegister.Blocks blocks,
            String path,
            Function<Block.Properties, T> factory,
            Supplier<Block.Properties> properties
    ) {
        return blocks.registerBlock(path, factory, properties);
    }

    /** Registers an item on NeoForge 26.x (attaching ResourceKey ID automatically). */
    public static <T extends Item> DeferredItem<T> registerItem(
            DeferredRegister.Items items,
            String path,
            Function<Item.Properties, T> factory,
            Supplier<Item.Properties> properties
    ) {
        return items.registerItem(path, factory, properties);
    }

    /** Registers a block item with localized tooltip lines on NeoForge 26.x. */
    public static DeferredItem<TreraTooltipBlockItem> registerBlockItem(
            DeferredRegister.Items items,
            String path,
            DeferredBlock<? extends Block> block,
            List<String> tooltipKeys
    ) {
        return items.registerItem(
                path,
                props -> new TreraTooltipBlockItem(block.get(), props.useBlockDescriptionPrefix(), tooltipKeys),
                Item.Properties::new
        );
    }

    /** Creates a BlockEntityType on NeoForge 26.x. */
    public static <T extends BlockEntity> BlockEntityType<T> createBlockEntityType(
            BlockEntityType.BlockEntitySupplier<T> factory,
            Block... blocks
    ) {
        return new BlockEntityType<>(factory, blocks);
    }

    /** Creates an EntityType on NeoForge 26.x. */
    public static <T extends Entity> EntityType<T> createEntityType(
            String path,
            EntityType.EntityFactory<T> factory,
            float width,
            float height,
            int clientTrackingRange,
            int updateInterval
    ) {
        return EntityType.Builder.<T>of(factory, MobCategory.MISC)
                .sized(width, height)
                .clientTrackingRange(clientTrackingRange)
                .updateInterval(updateInterval)
                .build(ResourceKey.create(
                        Registries.ENTITY_TYPE,
                        Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, path)
                ));
    }

    /** Creates a CustomPacketPayload.Type for an trera packet path. */
    public static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String path) {
        return new CustomPacketPayload.Type<>(
                Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, path)
        );
    }

    /** Registers all C2S and S2C payloads on NeoForge 26.x (split client handler registration). */
    public static void registerPayloads(
            IEventBus modBus,
            Dist side,
            String protocolVersion,
            Consumer<PayloadBinder> registrarCallback
    ) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> {
            var registrar = event.registrar(protocolVersion).executesOn(HandlerThread.MAIN);
            registrarCallback.accept(new PayloadBinder() {
                @Override
                public <T extends CustomPacketPayload> void playToServer(
                        CustomPacketPayload.Type<T> type,
                        StreamCodec<RegistryFriendlyByteBuf, T> codec,
                        IPayloadHandler<T> handler
                ) {
                    registrar.playToServer(type, codec, handler);
                }

                @Override
                public <T extends CustomPacketPayload> void playToClient(
                        CustomPacketPayload.Type<T> type,
                        StreamCodec<RegistryFriendlyByteBuf, T> codec,
                        IPayloadHandler<T> handler
                ) {
                    registrar.playToClient(type, codec);
                }
            });
        });
        if (side == Dist.CLIENT) {
            ClientBridge.registerClientHandlers(modBus, registrarCallback);
        }
    }

    /** Sends a payload from client to server. */
    public static void sendToServer(CustomPacketPayload payload) {
        ClientBridge.sendToServer(payload);
    }

    /** Sends a payload from server to a single player. */
    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    /** Registers sided item transfer and transactional FE energy capabilities on NeoForge 26.x. */
    public static void registerCapabilities(
            IEventBus modBus,
            Supplier<BlockEntityType<SmartPortBlockEntity>> smartPortType,
            Supplier<BlockEntityType<CargoStationBlockEntity>> cargoStationType,
            Supplier<BlockEntityType<CargoStationBlockEntity>> energyStationType,
            Supplier<BlockEntityType<CommBaseStationBlockEntity>> commBaseStationType,
            Supplier<OperationTerminalItem> operationTerminalItem
    ) {
        modBus.addListener(RegisterCapabilitiesEvent.class, event -> {
            event.registerBlockEntity(
                    Capabilities.Item.BLOCK,
                    smartPortType.get(),
                    (be, side) -> new WorldlyContainerWrapper(be, side == null ? Direction.UP : side)
            );
            event.registerBlockEntity(
                    Capabilities.Item.BLOCK,
                    cargoStationType.get(),
                    (be, side) -> new WorldlyContainerWrapper(be, side == null ? Direction.UP : side)
            );
            event.registerBlockEntity(
                    Capabilities.Item.BLOCK,
                    energyStationType.get(),
                    (be, side) -> side == null ? null : new WorldlyContainerWrapper(be, side) {
                        @Override
                        public long getCapacityAsLong(int slot, ItemResource item) {
                            long capacity = super.getCapacityAsLong(slot, item);
                            return slot < be.layout().chip ? Math.min(1, capacity) : capacity;
                        }

                        @Override
                        public int insert(int slot, ItemResource item, int amount, TransactionContext tx) {
                            if (slot < be.layout().chip) {
                                if (getAmountAsLong(slot) > 0) return 0;
                                amount = Math.min(1, amount);
                            }
                            return super.insert(slot, item, amount, tx);
                        }
                    }
            );
            event.registerBlockEntity(
                    Capabilities.Energy.BLOCK,
                    smartPortType.get(),
                    (be, side) -> side == null ? null : be.fePort
            );
            event.registerBlockEntity(
                    Capabilities.Energy.BLOCK,
                    cargoStationType.get(),
                    (be, side) -> side == null ? null : be.fePort
            );
            event.registerBlockEntity(
                    Capabilities.Energy.BLOCK,
                    energyStationType.get(),
                    (be, side) -> side == null ? null : NativeEnergy.port(be, side)
            );
            event.registerBlockEntity(
                    Capabilities.Energy.BLOCK,
                    commBaseStationType.get(),
                    (be, side) -> side == null ? null : be.fePort
            );
            OperationTerminalItem terminal = operationTerminalItem.get();
            event.registerItem(
                    Capabilities.Energy.ITEM,
                    (stack, itemAccess) -> new TerminalEnergyHandler(itemAccess, terminal),
                    terminal
            );
        });
    }

    /** Returns {@code true} if entities in chunk {@code (chunkX, chunkZ)} are loaded and ticking. */
    public static boolean isChunkEntityTicking(ServerLevel level, int chunkX, int chunkZ) {
        return level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(chunkX, chunkZ));
    }

    /** Loads a chunk synchronously up to FULL status without adding persistent chunk tickets. */
    public static ChunkAccess loadChunkForProbe(ServerLevel level, int chunkX, int chunkZ) {
        return level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);
    }

    /** Returns the loaded chunk if present without triggering chunk generation/loading. */
    public static ChunkAccess getLoadedChunk(ServerLevel level, int chunkX, int chunkZ) {
        if (!level.hasChunk(chunkX, chunkZ)) {
            return null;
        }
        return level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
    }

    /** Spawns an ItemStack drop at the given entity's location. */
    public static void spawnAtLocation(Entity entity, ServerLevel level, ItemStack stack) {
        if (!stack.isEmpty()) {
            entity.spawnAtLocation(level, stack);
        }
    }

    /** Returns the minimum build Y coordinate of the level. */
    public static int minBuildY(Level level) {
        return level.getMinY();
    }

    /** Returns the maximum build Y coordinate of the level. */
    public static int maxBuildY(Level level) {
        return level.getMaxY();
    }

    /** Reads a block state from a ChunkAccess. */
    public static BlockState getBlockStateFromChunk(ChunkAccess chunk, BlockPos pos) {
        return chunk.getBlockState(pos);
    }

    /** Marks a server-driven entity as needing an immediate client transform/motion sync. */
    public static void markEntityMoved(Entity entity) {
        entity.needsSync = true;
    }

    /**
     * Registers Transitera's datapack reload listener on NeoForge 26.x ({@link AddServerReloadListenersEvent}),
     * scanning both built-in {@code data/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json}
     * and third-party {@code data/<ns>/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json}.
     */
    public static void registerReloadListener(
            IEventBus gameBus,
            Runnable onReloadBegin,
            BiConsumer<String, String> onJsonEntry,
            Runnable onReloadComplete
    ) {
        gameBus.addListener(AddServerReloadListenersEvent.class, event -> event.addListener(
                Identifier.fromNamespaceAndPath(LogisticsConstants.MOD_ID, "data_reload"),
                new SimplePreparableReloadListener<Map<String, String>>() {
                    @Override
                    protected Map<String, String> prepare(ResourceManager manager, ProfilerFiller profiler) {
                        return scanDatapackJson(manager);
                    }

                    @Override
                    protected void apply(Map<String, String> entries, ResourceManager manager, ProfilerFiller profiler) {
                        onReloadBegin.run();
                        entries.forEach(onJsonEntry);
                        onReloadComplete.run();
                    }
                }
        ));
    }

    private static Map<String, String> scanDatapackJson(ResourceManager manager) {
        Map<String, String> result = new LinkedHashMap<>();
        String[] categories = {"vehicles", "rf_chips", "upgrades", "battery_fuels", "navigable_fluids"};
        for (String category : categories) {
            scanCategoryRoot(manager, category, category, true, result);
            scanCategoryRoot(manager, LogisticsConstants.MOD_ID + "/" + category, category, false, result);
        }
        return result;
    }

    private static void scanCategoryRoot(
            ResourceManager manager,
            String root,
            String category,
            boolean builtInNamespaceOnly,
            Map<String, String> result
    ) {
        Map<Identifier, Resource> found = manager.listResources(root, id -> id.getPath().endsWith(".json"));
        List<Identifier> keys = new ArrayList<>(found.keySet());
        keys.sort(Identifier::compareTo);
        for (Identifier id : keys) {
            if (builtInNamespaceOnly && !LogisticsConstants.MOD_ID.equals(id.getNamespace())) {
                continue;
            }
            Resource res = found.get(id);
            if (res == null) {
                continue;
            }
            try (BufferedReader reader = res.openAsReader()) {
                result.put(category + "|" + id, reader.lines().collect(Collectors.joining("\n")));
            } catch (Exception ignored) {
                // Malformed/unreadable resource skipped cleanly; TreraDataLoader logs parse errors
            }
        }
    }


    private static final class TerminalEnergyHandler implements EnergyHandler {
        private final ItemAccess itemAccess;
        private final OperationTerminalItem terminalItem;

        private TerminalEnergyHandler(ItemAccess itemAccess, OperationTerminalItem terminalItem) {
            this.itemAccess = itemAccess;
            this.terminalItem = terminalItem;
        }

        private boolean isValid() {
            ItemResource res = itemAccess.getResource();
            return res.is(terminalItem) && itemAccess.getAmount() == 1;
        }

        @Override
        public long getAmountAsLong() {
            ItemResource res = itemAccess.getResource();
            if (!res.is(terminalItem) || itemAccess.getAmount() != 1) {
                return 0L;
            }
            return OperationTerminalItem.getStoredFe(res.toStack(1));
        }

        @Override
        public long getCapacityAsLong() {
            return isValid() ? OperationTerminalItem.getMaxFe() : 0L;
        }

        @Override
        public int insert(int amount, TransactionContext transaction) {
            TransferPreconditions.checkNonNegative(amount);
            if (amount == 0) {
                return 0;
            }
            ItemResource res = itemAccess.getResource();
            if (!res.is(terminalItem) || itemAccess.getAmount() != 1) {
                return 0;
            }
            ItemStack copy = res.toStack(1);
            int accepted = OperationTerminalItem.receiveFe(copy, amount, false);
            if (accepted == 0) {
                return 0;
            }
            return itemAccess.exchange(ItemResource.of(copy), 1, transaction) == 1 ? accepted : 0;
        }

        @Override
        public int extract(int amount, TransactionContext transaction) {
            TransferPreconditions.checkNonNegative(amount);
            return 0;
        }
    }

    private static final class ClientBridge {
        private static void registerClientHandlers(
                IEventBus modBus,
                Consumer<PayloadBinder> registrarCallback
        ) {
            modBus.addListener(
                    RegisterClientPayloadHandlersEvent.class,
                    event -> registrarCallback.accept(new PayloadBinder() {
                        @Override
                        public <T extends CustomPacketPayload> void playToServer(
                                CustomPacketPayload.Type<T> type,
                                StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                IPayloadHandler<T> handler
                        ) {
                            // Server-bound payloads have no client handler.
                        }

                        @Override
                        public <T extends CustomPacketPayload> void playToClient(
                                CustomPacketPayload.Type<T> type,
                                StreamCodec<RegistryFriendlyByteBuf, T> codec,
                                IPayloadHandler<T> handler
                        ) {
                            event.register(type, HandlerThread.MAIN, handler);
                        }
                    })
            );
        }

        private static void sendToServer(CustomPacketPayload payload) {
            ClientPacketDistributor.sendToServer(payload);
        }
    }
    /** A single port and journal shared across all faces of a machine. */
    public static final class FePort extends SnapshotJournal<FeInput.State> implements EnergyHandler {
        private final FeInput ledger;
        private final net.minecraft.world.level.block.entity.BlockEntity owner;

        /** Binds this adapter to the machine and its private ledger. */
        public FePort(FeInput ledger, net.minecraft.world.level.block.entity.BlockEntity owner) {
            this.ledger = ledger;
            this.owner = owner;
        }

        @Override protected FeInput.State createSnapshot() { return ledger.snapshot(); }
        @Override protected void revertToSnapshot(FeInput.State state) { ledger.restore(state); }
        @Override protected void onRootCommit(FeInput.State before) { owner.setChanged(); }
        @Override public long getAmountAsLong() { return ledger.stored(); }
        @Override public long getCapacityAsLong() { return ledger.capacity(); }
        @Override public int extract(int amount, TransactionContext transaction) { return 0; }

        @Override
        public int insert(int amount, TransactionContext transaction) {
            if (owner.isRemoved() || !(owner.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) {
                return 0;
            }
            long now = level.getGameTime();
            if (ledger.receive(now, amount, true) == 0) {
                return 0;
            }
            updateSnapshots(transaction);
            return ledger.receive(now, amount, false);
        }
    }

}
