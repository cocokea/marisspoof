package me.maris.marisspoof.storage;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import me.maris.marisspoof.MarisSpoofPlugin;
import me.maris.marisspoof.PluginConfig;

public final class PunishmentStorage {
    public record PunishmentDecision(int attempts, boolean tempBan) {}

    private final MarisSpoofPlugin plugin;
    private final PluginConfig config;
    private final String jdbcUrl;
    private final String username;
    private final String password;

    public PunishmentStorage(MarisSpoofPlugin plugin, PluginConfig config) {
        this.plugin = plugin;
        this.config = config;
        String type = config.databaseType() == null ? "sqlite" : config.databaseType().toLowerCase(Locale.ROOT);
        if (type.equals("mysql") || type.equals("mariadb")) {
            this.jdbcUrl = "jdbc:mysql://" + config.mysqlHost() + ":" + config.mysqlPort() + "/" + config.mysqlDatabase() + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true";
            this.username = config.mysqlUsername();
            this.password = config.mysqlPassword();
        } else {
            File dbFile = new File(plugin.getDataFolder(), config.sqliteFile());
            File parent = dbFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            this.jdbcUrl = "jdbc:sqlite:" + dbFile.getAbsolutePath();
            this.username = null;
            this.password = null;
        }
    }

    public void initAsync() {
        this.plugin.platformScheduler().runAsync(() -> {
            try {
                ensureSchema();
            } catch (SQLException exception) {
                this.plugin.getLogger().warning("Failed to initialize punishment storage: " + exception.getMessage());
            }
        });
    }

    public void recordViolation(UUID uuid, String labels, Consumer<PunishmentDecision> callback) {
        this.plugin.platformScheduler().runAsync(() -> {
            PunishmentDecision decision;
            try {
                decision = recordViolationSync(uuid, labels);
            } catch (SQLException exception) {
                this.plugin.getLogger().warning("Failed to update punishment attempts for " + uuid + ": " + exception.getMessage());
                decision = new PunishmentDecision(1, false);
            }
            PunishmentDecision finalDecision = decision;
            this.plugin.platformScheduler().runGlobal(() -> callback.accept(finalDecision));
        });
    }

    private PunishmentDecision recordViolationSync(UUID uuid, String labels) throws SQLException {
        int warningKickAmount = this.config.warningKickAmount();
        if (warningKickAmount == 0) {
            resetViolationSync(uuid);
            return new PunishmentDecision(1, true);
        }

        ensureSchema();
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            int attempts = 0;
            String oldLabels = null;
            try (PreparedStatement statement = connection.prepareStatement("SELECT attempts, labels FROM marisspoof_punishments WHERE uuid = ?")) {
                statement.setString(1, uuid.toString());
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        attempts = result.getInt("attempts");
                        oldLabels = result.getString("labels");
                    }
                }
            }

            int nextAttempts = labels.equals(oldLabels) ? attempts + 1 : 1;
            boolean tempBan = nextAttempts > warningKickAmount;
            if (tempBan) {
                try (PreparedStatement delete = connection.prepareStatement("DELETE FROM marisspoof_punishments WHERE uuid = ?")) {
                    delete.setString(1, uuid.toString());
                    delete.executeUpdate();
                }
                connection.commit();
                return new PunishmentDecision(nextAttempts, true);
            }

            if (attempts == 0) {
                try (PreparedStatement insert = connection.prepareStatement("INSERT INTO marisspoof_punishments(uuid, labels, attempts) VALUES(?, ?, ?)")) {
                    insert.setString(1, uuid.toString());
                    insert.setString(2, labels);
                    insert.setInt(3, nextAttempts);
                    insert.executeUpdate();
                }
            } else {
                try (PreparedStatement update = connection.prepareStatement("UPDATE marisspoof_punishments SET labels = ?, attempts = ? WHERE uuid = ?")) {
                    update.setString(1, labels);
                    update.setInt(2, nextAttempts);
                    update.setString(3, uuid.toString());
                    update.executeUpdate();
                }
            }
            connection.commit();
            return new PunishmentDecision(nextAttempts, false);
        }
    }

    private void resetViolationSync(UUID uuid) throws SQLException {
        ensureSchema();
        try (Connection connection = connection();
             PreparedStatement delete = connection.prepareStatement("DELETE FROM marisspoof_punishments WHERE uuid = ?")) {
            delete.setString(1, uuid.toString());
            delete.executeUpdate();
        }
    }

    private void ensureSchema() throws SQLException {
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS marisspoof_punishments (uuid VARCHAR(36) PRIMARY KEY, labels TEXT NOT NULL, attempts INTEGER NOT NULL)");
        }
    }

    private Connection connection() throws SQLException {
        if (this.username == null) {
            return DriverManager.getConnection(this.jdbcUrl);
        }
        return DriverManager.getConnection(this.jdbcUrl, this.username, this.password);
    }
}
