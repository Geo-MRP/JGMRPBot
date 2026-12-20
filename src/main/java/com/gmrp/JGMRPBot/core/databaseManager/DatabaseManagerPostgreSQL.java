/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.databaseManager;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import com.gmrp.JGMRPBot.BotConfig;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Database manager for PostgreSQL.
 */
public class DatabaseManagerPostgreSQL implements DatabaseManager {

	private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseManagerPostgreSQL.class);

	private final String url;
	private final String user;
	private final String password;

	public DatabaseManagerPostgreSQL() {
		BotConfig config = BotConfig.getInstance();
		this.url = config.getDbUrl();
		this.user = config.getDbUser();
		this.password = config.getDbPassword();
		LOGGER.info("PostgreSQL Database Manager initialized");
	}

	@Override
	public Connection openConnection() throws DatabaseManagerException {
		try {
			LOGGER.trace("Attempting to get PostgreSQL database connection");
			return DriverManager.getConnection(url, user, password);
		} catch (SQLException e) {
			LOGGER.error("Failed to connect to PostgreSQL database", e);
			throw new DatabaseManagerException("Failed to connect to PostgreSQL database", e);
		}
	}

	@Override
	public boolean testConnection() {
		LOGGER.info("Testing PostgreSQL database connection");
		try (Connection connection = openConnection();
				Statement statement = connection.createStatement();
				ResultSet resultSet = statement.executeQuery("SELECT 1")) {
			if (resultSet.next()) {
				LOGGER.info("Database connection OK (PostgreSQL). Test result: {}", resultSet.getInt(1));
				return true;
			}
		} catch (DatabaseManagerException | SQLException e) {
			LOGGER.error("Database connection FAILED (PostgreSQL): {}", e.getMessage(), e);
		}
		return false;
	}

	@Override
	public void close() {
		LOGGER.debug("Closing PostgreSQL database manager (connections are closed per operation)");
	}

	@Override
	public String getConfigKey(String key) throws DatabaseManagerException {
		LOGGER.debug("Retrieving config value for key: {}", key);
		try (Connection connection = openConnection();
				PreparedStatement preparedStatement = connection
						.prepareStatement("SELECT CONFIG_VALUE FROM CONFIG WHERE CONFIG_KEY = ?")) {
			preparedStatement.setString(1, key);
			try (ResultSet resultSet = preparedStatement.executeQuery()) {
				if (!resultSet.next()) {
					LOGGER.warn("Config key '{}' not found in the database", key);
					throw new DatabaseManagerException(key + " not found in the database.");
				}
				return resultSet.getString(1);
			}
		} catch (DatabaseManagerException | SQLException e) {
			LOGGER.error("Failed to get config value for key '{}' from PostgreSQL database", key, e);
			throw new DatabaseManagerException("Failed to get config value from database", e);
		}
	}
}
