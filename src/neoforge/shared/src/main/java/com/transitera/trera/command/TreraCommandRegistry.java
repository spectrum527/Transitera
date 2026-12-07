package com.transitera.trera.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;

/**
 * Open subcommand registry allowing third-party addons to attach custom subcommands beneath
 * {@code /trera}.
 */
public final class TreraCommandRegistry {

    private static final List<Consumer<LiteralArgumentBuilder<CommandSourceStack>>> CONTRIBUTORS =
            new CopyOnWriteArrayList<>();

    private TreraCommandRegistry() {
    }

    /** Registers a callback that attaches additional subcommand branches to {@code /trera}. */
    public static void registerSubcommand(Consumer<LiteralArgumentBuilder<CommandSourceStack>> contributor) {
        CONTRIBUTORS.add(Objects.requireNonNull(contributor, "contributor"));
    }

    /** Applies all registered subcommand contributors to the root {@code /trera} builder. */
    public static void applyAll(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (Consumer<LiteralArgumentBuilder<CommandSourceStack>> contributor : CONTRIBUTORS) {
            contributor.accept(root);
        }
    }

    /** Clears all registered contributors (for test isolation). */
    public static void clear() {
        CONTRIBUTORS.clear();
    }
}
