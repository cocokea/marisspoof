package me.maris.marisspoof.command;

import java.util.List;
import java.util.Locale;
import me.maris.marisspoof.MarisSpoofPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class MarisSpoofCommand implements CommandExecutor, TabCompleter {
    private final MarisSpoofPlugin plugin;

    public MarisSpoofCommand(MarisSpoofPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("marisspoof.command.use")) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().noPermission()));
            return true;
        }
        if (args.length == 0) {
            return false;
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);
        return switch (subCommand) {
            case "reload" -> handleReload(sender);
            case "check" -> handleCheck(sender, args);
            case "alerts" -> handleAlerts(sender);
            case "translate" -> handleTranslate(sender, args);
            default -> false;
        };
    }

    private boolean handleReload(CommandSender sender) {
        if (!sender.hasPermission("marisspoof.command.reload")) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().noPermission()));
            return true;
        }
        this.plugin.reloadPlugin();
        sender.sendMessage(this.plugin.messages().format(this.plugin.messages().reloaded()));
        return true;
    }


    private boolean handleAlerts(CommandSender sender) {
        if (!sender.hasPermission("marisspoof.command.alerts")) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().noPermission()));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(this.plugin.messages().format("%prefix%&cOnly players can toggle alerts."));
            return true;
        }
        this.plugin.alertService().toggleAlerts(player);
        return true;
    }

    private boolean handleTranslate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("marisspoof.command.translate")) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().noPermission()));
            return true;
        }
        if (args.length < 3) {
            return false;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().playerNotFound()));
            return true;
        }
        if (target.hasPermission("marisspoof.bypass")) {
            return true;
        }
        String key = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)).trim();
        if (key.isBlank()) {
            return false;
        }
        if (sender instanceof Player player) {
            this.plugin.alertService().sendTranslateSent(player, target.getName());
        } else {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().translateSent(), "%player%", target.getName()));
        }
        this.plugin.probeService().checkKey(sender, target, key);
        return true;
    }

    private boolean handleCheck(CommandSender sender, String[] args) {
        if (!sender.hasPermission("marisspoof.command.check")) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().noPermission()));
            return true;
        }
        if (args.length < 2) {
            return false;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(this.plugin.messages().format(this.plugin.messages().playerNotFound()));
            return true;
        }
        if (target.hasPermission("marisspoof.bypass")) {
            return true;
        }
        this.plugin.probeService().check(sender, target);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("marisspoof.command.use")) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("alerts", "check", "reload", "translate").stream()
                    .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .filter(value -> !value.equals("check") || sender.hasPermission("marisspoof.command.check"))
                    .filter(value -> !value.equals("reload") || sender.hasPermission("marisspoof.command.reload"))
                    .filter(value -> !value.equals("alerts") || sender.hasPermission("marisspoof.command.alerts"))
                    .filter(value -> !value.equals("translate") || sender.hasPermission("marisspoof.command.translate"))
                    .toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("check") || args[0].equalsIgnoreCase("translate")) && (sender.hasPermission("marisspoof.command.check") || sender.hasPermission("marisspoof.command.translate"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        return List.of();
    }
}
