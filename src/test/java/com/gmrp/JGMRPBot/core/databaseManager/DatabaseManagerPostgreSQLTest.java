/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.databaseManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import com.gmrp.JGMRPBot.BotConfig;

public class DatabaseManagerPostgreSQLTest {
	private static final String URL = "jdbc:postgresql://localhost:5432/test";
	private static final String USER = "user";
	private static final String PASSWORD = "password";

	@Test
	void testConnection_shouldReturnTrueWhenQuerySucceeds() throws Exception {
		Connection connection = mock(Connection.class);
		Statement statement = mock(Statement.class);
		ResultSet resultSet = mock(ResultSet.class);
		BotConfig config = mockConfig();

		when(connection.createStatement()).thenReturn(statement);
		when(statement.executeQuery("SELECT 1")).thenReturn(resultSet);
		when(resultSet.next()).thenReturn(true);

		try (MockedStatic<DriverManager> driverManager = mockStatic(DriverManager.class);
				MockedStatic<BotConfig> botConfig = mockStatic(BotConfig.class)) {
			driverManager.when(() -> DriverManager.getConnection(URL, USER, PASSWORD)).thenReturn(connection);
			botConfig.when(BotConfig::getInstance).thenReturn(config);

			DatabaseManagerPostgreSQL manager = new DatabaseManagerPostgreSQL();

			assertTrue(manager.testConnection());
			verify(resultSet).close();
			verify(statement).close();
			verify(connection).close();
		}
	}

	@Test
	void getConfigKey_shouldReturnConfiguredValue() throws Exception {
		Connection connection = mock(Connection.class);
		PreparedStatement preparedStatement = mock(PreparedStatement.class);
		ResultSet resultSet = mock(ResultSet.class);
		BotConfig config = mockConfig();

		when(connection.prepareStatement("SELECT CONFIG_VALUE FROM CONFIG WHERE CONFIG_KEY = ?"))
				.thenReturn(preparedStatement);
		when(preparedStatement.executeQuery()).thenReturn(resultSet);
		when(resultSet.next()).thenReturn(true);
		when(resultSet.getString(1)).thenReturn("12345");

		try (MockedStatic<DriverManager> driverManager = mockStatic(DriverManager.class);
				MockedStatic<BotConfig> botConfig = mockStatic(BotConfig.class)) {
			driverManager.when(() -> DriverManager.getConnection(URL, USER, PASSWORD)).thenReturn(connection);
			botConfig.when(BotConfig::getInstance).thenReturn(config);

			DatabaseManagerPostgreSQL manager = new DatabaseManagerPostgreSQL();

			assertEquals("12345", manager.getConfigKey("OWNER"));
			verify(preparedStatement).setString(1, "OWNER");
		}
	}

	private BotConfig mockConfig() {
		BotConfig config = mock(BotConfig.class);
		when(config.getDbUrl()).thenReturn(URL);
		when(config.getDbUser()).thenReturn(USER);
		when(config.getDbPassword()).thenReturn(PASSWORD);
		return config;
	}
}
