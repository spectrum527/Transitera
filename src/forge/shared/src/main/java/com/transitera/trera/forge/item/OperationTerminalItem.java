package com.transitera.trera.forge.item;

import com.transitera.trera.core.BlockPos3i;
import com.transitera.trera.core.CommBinding;
import com.transitera.trera.core.EnergyUnits;
import com.transitera.trera.core.LogisticsConstants;
import com.transitera.trera.forge.ForgeCompat;
import com.transitera.trera.forge.TreraRegistries;
import com.transitera.trera.forge.block.CommBaseStationBlock;
import com.transitera.trera.forge.util.TreraCoords;
import com.transitera.trera.forge.util.TerminalSessionService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;

/**
 * Handheld Operation Terminal item ({@code trera:operation_terminal}) storing bound Communication Base
 * Stations and an internal FE/FE rechargeable battery ({@value LogisticsConstants#TERMINAL_CAPACITY_FE} FE
 * / {@code 40,000 FE}, LV {@value LogisticsConstants#TERMINAL_INPUT_FE_PER_TICK} FE/t = {@code 128 FE/t}).
 */
public class OperationTerminalItem extends Item {
    // Carried on the stack so ItemAccess exchanges roll the budget back with the FE balance.
    private static final String INPUT_TICK = "trera_input_tick";
    private static final String INPUT_USED = "trera_input_fe";
    private static final long SESSION = java.util.concurrent.ThreadLocalRandom.current().nextLong();


    public static final String TAG_TERMINAL_ID = "treraTerminalId";
    public static final String TAG_TERMINAL_FE = "trera_fe";
    public static final String TAG_BINDINGS = "treraBindings";

    private static final int BAR_COLOR_CYAN = 0x38D9FF;

    /** Result of attempting to bind a Communication Base Station to a terminal. */
    public enum BindResult {
        BOUND,
        ALREADY_BOUND,
        LIMIT_REACHED
    }

    public OperationTerminalItem(Properties properties) {
        super(properties);
    }

    /** Creates a fully charged ({@value LogisticsConstants#TERMINAL_CAPACITY_FE} FE) terminal stack. */
    public static ItemStack createChargedStack() {
        ItemStack stack = new ItemStack(TreraRegistries.OPERATION_TERMINAL_ITEM.get());
        setStoredFe(stack, LogisticsConstants.TERMINAL_CAPACITY_FE);
        return stack;
    }

    // --- Persistent Stack Data Helpers ---

    /** Returns the terminal's persistent UUID string, or {@code ""} if not yet initialized. */
    public static String getTerminalId(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_TERMINAL_ID, Tag.TAG_STRING)) {
            return "";
        }
        return tag.getString(TAG_TERMINAL_ID);
    }

    /** Ensures the terminal stack has a persistent UUID string and returns it. */
    public static String getOrCreateTerminalId(ItemStack stack) {
        CompoundTag tag = stack.getOrCreateTag();
        String existing = tag.getString(TAG_TERMINAL_ID);
        if (existing != null && !existing.isBlank()) {
            return existing;
        }
        String created = UUID.randomUUID().toString();
        tag.putString(TAG_TERMINAL_ID, created);
        return created;
    }

    /** Reads native FE without touching the binding data. */
    public static int getStoredFe(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof OperationTerminalItem)) {
            return 0;
        }
        long stored = stack.hasTag() ? stack.getTag().getLong(TAG_TERMINAL_FE) : 0L;
        return (int) Math.max(0, Math.min(getMaxFe(), stored));
    }

    /** Terminal capacity in FE. */
    public static int getMaxFe() {
        return LogisticsConstants.TERMINAL_CAPACITY_FE;
    }

    /** Persists a single terminal's balance. */
    public static void setStoredFe(ItemStack stack, long amount) {
        if (stack.getCount() != 1 || !(stack.getItem() instanceof OperationTerminalItem)) {
            return;
        }
        if (amount < 0 || amount > getMaxFe()) {
            throw new IllegalArgumentException("Invalid terminal balance " + amount);
        }
        stack.getOrCreateTag().putLong(TAG_TERMINAL_FE, amount);
    }

    /** Receives FE up to this terminal's input limit and remaining space. */
    public static int receiveFe(ItemStack stack, int offeredFe, boolean simulate) {
        if (stack == null || stack.getCount() != 1 || !(stack.getItem() instanceof OperationTerminalItem) || offeredFe <= 0) {
            return 0;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null && !simulate) {
            return 0;
        }
        long now = server == null ? 0L : SESSION + server.getTickCount();
        int stored = getStoredFe(stack);
        int rate = LogisticsConstants.TERMINAL_INPUT_FE_PER_TICK;
        CompoundTag tag = stack.getTag();
        int used = tag != null && tag.getLong(INPUT_TICK) == now
                ? Math.max(0, tag.getInt(INPUT_USED)) : 0;
        int accepted = (int) Math.min(offeredFe, Math.min(Math.max(0, rate - used), getMaxFe() - stored));
        if (accepted > 0 && !simulate) {
            setStoredFe(stack, stored + accepted);
            var data = stack.getOrCreateTag();
            data.putLong(INPUT_TICK, now);
            data.putInt(INPUT_USED, used + accepted);
        }
        return accepted;
    }

    /** Reads all unique, ordered {@link CommBinding} entries stored on {@code stack}. */
    public static List<CommBinding> getBindings(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_BINDINGS, Tag.TAG_LIST)) {
            return List.of();
        }
        ListTag listTag = tag.getList(TAG_BINDINGS, Tag.TAG_COMPOUND);
        Set<CommBinding> unique = new LinkedHashSet<>();
        for (int i = 0; i < listTag.size() && unique.size() < LogisticsConstants.TERMINAL_MAX_BINDINGS; i++) {
            CompoundTag entry = listTag.getCompound(i);
            String dim = entry.getString("dim");
            if (dim == null || dim.isBlank()) {
                continue;
            }
            BlockPos3i pos = new BlockPos3i(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"));
            unique.add(new CommBinding(dim, pos));
        }
        return List.copyOf(unique);
    }

    /** Persists {@code bindings} onto {@code stack}, preserving uniqueness and max binding cap. */
    public static void setBindings(ItemStack stack, List<CommBinding> bindings) {
        ListTag listTag = new ListTag();
        Set<CommBinding> seen = new LinkedHashSet<>();
        if (bindings != null) {
            for (CommBinding binding : bindings) {
                if (binding == null || seen.size() >= LogisticsConstants.TERMINAL_MAX_BINDINGS) {
                    continue;
                }
                if (seen.add(binding)) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("dim", binding.dimensionId());
                    entry.putInt("x", binding.pos().x());
                    entry.putInt("y", binding.pos().y());
                    entry.putInt("z", binding.pos().z());
                    listTag.add(entry);
                }
            }
        }
        stack.getOrCreateTag().put(TAG_BINDINGS, listTag);
    }

    /** Returns {@code true} if {@code stack} is bound to the given dimension and block position. */
    public static boolean isBoundTo(ItemStack stack, String dimensionId, BlockPos pos) {
        if (dimensionId == null || dimensionId.isBlank() || pos == null) {
            return false;
        }
        CommBinding target = new CommBinding(dimensionId, TreraCoords.toCore(pos));
        return getBindings(stack).contains(target);
    }

    /** Attempts to bind {@code (dimensionId, pos)} onto {@code stack}. */
    public static BindResult bind(ItemStack stack, String dimensionId, BlockPos pos) {
        getOrCreateTerminalId(stack);
        CommBinding target = new CommBinding(dimensionId, TreraCoords.toCore(pos));
        List<CommBinding> current = new ArrayList<>(getBindings(stack));
        if (current.contains(target)) {
            return BindResult.ALREADY_BOUND;
        }
        if (current.size() >= LogisticsConstants.TERMINAL_MAX_BINDINGS) {
            return BindResult.LIMIT_REACHED;
        }
        current.add(target);
        setBindings(stack, current);
        return BindResult.BOUND;
    }

    /** Removes {@code (dimensionId, pos)} from {@code stack}'s bindings; returns {@code true} if removed. */
    public static boolean unbind(ItemStack stack, String dimensionId, BlockPos pos) {
        CommBinding target = new CommBinding(dimensionId, TreraCoords.toCore(pos));
        List<CommBinding> current = new ArrayList<>(getBindings(stack));
        boolean removed = current.remove(target);
        if (removed) {
            setBindings(stack, current);
        }
        return removed;
    }

    // --- Comm Base Station Binding Interaction ---

    /**
     * Handles binding (normal right-click) or unbinding (sneak-right-click) against a
     * {@link CommBaseStationBlock} on the server and displays localized actionbar feedback.
     */
    public static void interactWithCommStation(
            ServerLevel level,
            BlockPos pos,
            Player player,
            ItemStack stack
    ) {
        String dimId = level.dimension().location().toString();
        if (player.isShiftKeyDown()) {
            if (unbind(stack, dimId, pos)) {
                player.displayClientMessage(
                        Component.translatable("status.trera.terminal.unbound", pos.getX(), pos.getY(), pos.getZ()),
                        true
                );
            } else {
                player.displayClientMessage(Component.translatable("status.trera.terminal.not_bound"), true);
            }
            return;
        }

        BindResult result = bind(stack, dimId, pos);
        switch (result) {
            case BOUND -> player.displayClientMessage(
                    Component.translatable(
                            "status.trera.terminal.bound",
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            getBindings(stack).size(),
                            LogisticsConstants.TERMINAL_MAX_BINDINGS
                    ),
                    true
            );
            case ALREADY_BOUND -> player.displayClientMessage(
                    Component.translatable("status.trera.terminal.already_bound", pos.getX(), pos.getY(), pos.getZ()),
                    true
            );
            case LIMIT_REACHED -> player.displayClientMessage(
                    Component.translatable("status.trera.terminal.limit_reached", LogisticsConstants.TERMINAL_MAX_BINDINGS),
                    true
            );
        }
    }

    // --- Item Overrides ---

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (level.getBlockState(pos).getBlock() instanceof CommBaseStationBlock) {
            Player player = context.getPlayer();
            if (level instanceof ServerLevel serverLevel && player != null) {
                interactWithCommStation(serverLevel, pos, player, context.getItemInHand());
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            TerminalSessionService.sendTerminalSync(serverPlayer, stack, true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        double ratio = getStoredFe(stack) / (double) LogisticsConstants.TERMINAL_CAPACITY_FE;
        return Mth.clamp((int) Math.round(13.0 * ratio), 0, 13);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return BAR_COLOR_CYAN;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ForgeCompat.isSameItem(oldStack, newStack);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            @Nullable Level level,
            List<Component> tooltip,
            TooltipFlag flag
    ) {
        double fe = getStoredFe(stack);
        double maxFe = LogisticsConstants.TERMINAL_CAPACITY_FE;
        tooltip.add(Component.translatable(
                "tooltip.trera.operation_terminal.energy",
                (long) Math.floor(fe),
                (long) Math.floor(maxFe)
        ).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable(
                "tooltip.trera.operation_terminal.bound_count",
                getBindings(stack).size()
        ).withStyle(ChatFormatting.GOLD));

        super.appendHoverText(stack, level, tooltip, flag);
    }

    @Override
    @Nullable
    public ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        return new TerminalEnergyProvider(stack);
    }

    private static final class TerminalEnergyProvider implements ICapabilityProvider {

        private final LazyOptional<IEnergyStorage> holder;

        private TerminalEnergyProvider(ItemStack stack) {
            IEnergyStorage storage = new IEnergyStorage() {
                @Override
                public int receiveEnergy(int maxReceive, boolean simulate) {
                    return receiveFe(stack, maxReceive, simulate);
                }

                @Override
                public int extractEnergy(int maxExtract, boolean simulate) {
                    return 0;
                }

                @Override
                public int getEnergyStored() {
                    return getStoredFe(stack);
                }

                @Override
                public int getMaxEnergyStored() {
                    return getMaxFe();
                }

                @Override
                public boolean canExtract() {
                    return false;
                }

                @Override
                public boolean canReceive() {
                    return true;
                }
            };
            this.holder = LazyOptional.of(() -> storage);
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
            if (cap == ForgeCapabilities.ENERGY) {
                return this.holder.cast();
            }
            return LazyOptional.empty();
        }
    }
}
