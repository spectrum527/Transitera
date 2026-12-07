package com.transitera.trera.forge.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;

/**
 * Open command extension point allowing third-party logistics addons to register subcommands
 * under {@code /trera <subcommand>}.
 */
public final class TreraCommandRegistry {

    private static final List<Consumer<LiteralArgumentBuilder<CommandSourceStack>>> HOOKS =
            new CopyOnWriteArrayList<>();

    private TreraCommandRegistry() {
    }

    /** Registers a subcommand contributor invoked whenever {@code /trera} is built. */
    public static void registerSubcommand(Consumer<LiteralArgumentBuilder<CommandSourceStack>> contributor) {
        Objects.requireNonNull(contributor, "contributor must not be null");
        HOOKS.add(contributor);
    }

    /** Applies all registered addon subcommand hooks to the root {@code /trera} command builder. */
    public static void applyAll(LiteralArgumentBuilder<CommandSourceStack> root) {
        if (root == null) {
            return;
        }
        for (Consumer<LiteralArgumentBuilder<CommandSourceStack>> hook : HOOKS) {
            hook.accept(root);
        }
    }

    /** Clears all registered subcommand hooks (for test isolation). */
    public static void clear() {
        HOOKS.clear();
    }
}
