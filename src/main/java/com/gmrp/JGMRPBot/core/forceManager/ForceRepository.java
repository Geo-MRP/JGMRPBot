/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.forceManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManager;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;

/**
 * JDBC repository for the normalized force, delegate, tag, and territory
 * tables.
 */
public class ForceRepository {

	private static final int MAX_DELEGATES_PER_FORCE = 3;

	private final DatabaseManager databaseManager;

	public ForceRepository(DatabaseManager databaseManager) {
		this.databaseManager = databaseManager;
	}

	public List<Force> getAllForces() throws DatabaseManagerException {
		try (Connection connection = databaseManager.openConnection()) {
			Map<Long, List<ForceDelegate>> delegates = new HashMap<>();
			Map<Long, List<String>> tags = new HashMap<>();
			Map<Long, List<String>> territories = new HashMap<>();
			try (Statement statement = connection.createStatement();
					ResultSet resultSet = statement.executeQuery(
							"SELECT FORCE_ID, DISCORD_ID, IS_LEADER FROM DELEGATES ORDER BY FORCE_ID, IS_LEADER DESC, DISCORD_ID")) {
				while (resultSet.next()) {
					long forceId = resultSet.getLong("FORCE_ID");
					delegates.computeIfAbsent(forceId, ignored -> new ArrayList<>())
							.add(new ForceDelegate(resultSet.getString("DISCORD_ID"),
									resultSet.getInt("IS_LEADER") == 1));
				}
			}
			loadNames(connection, "SELECT FORCE_ID, TAG FROM FORCE_TAGS ORDER BY FORCE_ID, TAG", "TAG", tags);
			loadNames(connection,
					"SELECT FORCE_ID, TERRITORY_NAME FROM TERRITORIES ORDER BY FORCE_ID, TERRITORY_NAME",
					"TERRITORY_NAME", territories);

			List<Force> forces = new ArrayList<>();
			try (Statement statement = connection.createStatement();
					ResultSet resultSet = statement.executeQuery(
							"SELECT FORCE_ID, FORCE_ACRONYM, FORCE_NAME, MAP_COLOR, MEMBER_COUNT, INVITE_INFO, "
									+ "FREEZE_UNTIL FROM FORCES ORDER BY FORCE_ACRONYM")) {
				while (resultSet.next()) {
					long forceId = resultSet.getLong("FORCE_ID");
					forces.add(new Force(forceId, resultSet.getString("FORCE_ACRONYM"),
							resultSet.getString("FORCE_NAME"), resultSet.getString("MAP_COLOR"),
							resultSet.getInt("MEMBER_COUNT"), resultSet.getString("INVITE_INFO"),
							resultSet.getLong("FREEZE_UNTIL"),
							delegates.getOrDefault(forceId, List.of()), tags.getOrDefault(forceId, List.of()),
							territories.getOrDefault(forceId, List.of())));
				}
			}
			return List.copyOf(forces);
		} catch (SQLException e) {
			throw new DatabaseManagerException("Failed to retrieve forces", e);
		}
	}

	public Optional<Force> getForceByAcronym(String acronym) throws DatabaseManagerException {
		return getAllForces().stream().filter(force -> force.acronym().equalsIgnoreCase(acronym)).findFirst();
	}

	public Force createForce(String acronym, String name, String mapColor, String inviteInfo, int memberCount,
			String leaderDiscordId)
			throws DatabaseManagerException {
		String normalizedAcronym = normalizeRequired(acronym, "Force acronym", 32).toUpperCase(Locale.ROOT);
		String normalizedName = normalizeRequired(name, "Force name", 200);
		String normalizedColor = normalizeColor(mapColor);
		String normalizedInviteInfo = normalizeRequired(inviteInfo, "Invite information", 4000);
		validateMemberCount(memberCount);
		String normalizedLeaderId = normalizeDiscordId(leaderDiscordId, "Leader Discord ID");
		return inTransaction(connection -> {
			ensureForceIdentityAvailable(connection, normalizedAcronym, normalizedName, null);
			ensureColorAvailable(connection, normalizedColor, null);
			try (PreparedStatement statement = connection.prepareStatement(
					"INSERT INTO FORCES (FORCE_ACRONYM, FORCE_NAME, MAP_COLOR, MEMBER_COUNT, INVITE_INFO) "
							+ "VALUES (?, ?, ?, ?, ?)")) {
				statement.setString(1, normalizedAcronym);
				statement.setString(2, normalizedName);
				statement.setString(3, normalizedColor);
				statement.setInt(4, memberCount);
				statement.setString(5, normalizedInviteInfo);
				statement.executeUpdate();
			}
			long forceId = findForceId(connection, normalizedAcronym);
			try (PreparedStatement statement = connection.prepareStatement(
					"INSERT INTO DELEGATES (DISCORD_ID, FORCE_ID, IS_LEADER) VALUES (?, ?, 1)")) {
				statement.setString(1, normalizedLeaderId);
				statement.setLong(2, forceId);
				statement.executeUpdate();
			}
			return findForce(connection, forceId);
		});
	}

	public void deleteForce(long forceId) throws DatabaseManagerException {
		inTransaction(connection -> {
			try (PreparedStatement statement = connection.prepareStatement("DELETE FROM FORCES WHERE FORCE_ID = ?")) {
				statement.setLong(1, forceId);
				if (statement.executeUpdate() == 0) {
					throw new DatabaseManagerException("Force not found.");
				}
			}
			return null;
		});
	}

	public void updateForceInfo(long forceId, String acronym, String name) throws DatabaseManagerException {
		String normalizedAcronym = acronym == null
				? null
				: normalizeRequired(acronym, "Force acronym", 32).toUpperCase(Locale.ROOT);
		String normalizedName = name == null ? null : normalizeRequired(name, "Force name", 200);
		if (normalizedAcronym == null && normalizedName == null) {
			throw new DatabaseManagerException("Provide a new force acronym, force name, or both.");
		}
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			ensureForceIdentityAvailable(connection, normalizedAcronym, normalizedName, forceId);
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE FORCES SET FORCE_ACRONYM = COALESCE(?, FORCE_ACRONYM), "
							+ "FORCE_NAME = COALESCE(?, FORCE_NAME) WHERE FORCE_ID = ?")) {
				statement.setString(1, normalizedAcronym);
				statement.setString(2, normalizedName);
				statement.setLong(3, forceId);
				statement.executeUpdate();
			}
			return null;
		});
	}

	public void updateMapColor(long forceId, String mapColor) throws DatabaseManagerException {
		String normalizedColor = normalizeColor(mapColor);
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			ensureColorAvailable(connection, normalizedColor, forceId);
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE FORCES SET MAP_COLOR = ? WHERE FORCE_ID = ?")) {
				statement.setString(1, normalizedColor);
				statement.setLong(2, forceId);
				statement.executeUpdate();
			}
			return null;
		});
	}

	public void updateMemberCount(long forceId, int memberCount) throws DatabaseManagerException {
		validateMemberCount(memberCount);
		updateForceValue("MEMBER_COUNT", memberCount, forceId);
	}

	public void updateInviteInfo(long forceId, String inviteInfo) throws DatabaseManagerException {
		String normalizedInviteInfo = normalizeRequired(inviteInfo, "Invite information", 4000);
		updateForceValue("INVITE_INFO", normalizedInviteInfo, forceId);
	}

	public void updateFreezeDuration(long forceId, int durationDays) throws DatabaseManagerException {
		if (durationDays < 0) {
			throw new DatabaseManagerException("Freeze duration cannot be negative. Use 0 to unfreeze.");
		}
		long freezeUntil = durationDays == 0 ? 0 : Instant.now().getEpochSecond() + durationDays * 86400L;
		updateForceValue("FREEZE_UNTIL", freezeUntil, forceId);
	}

	private void updateForceValue(String column, Object value, long forceId) throws DatabaseManagerException {
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE FORCES SET " + column + " = ? WHERE FORCE_ID = ?")) {
				statement.setObject(1, value);
				statement.setLong(2, forceId);
				statement.executeUpdate();
			}
			return null;
		});
	}

	public void updateDelegate(long forceId, String oldDiscordId, String newDiscordId)
			throws DatabaseManagerException {
		if (oldDiscordId == null && newDiscordId == null) {
			throw new DatabaseManagerException("Provide an old delegate, a new delegate, or both.");
		}
		String oldId = oldDiscordId == null ? null : normalizeDiscordId(oldDiscordId, "Old delegate Discord ID");
		String newId = newDiscordId == null ? null : normalizeDiscordId(newDiscordId, "New delegate Discord ID");
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			if (oldId != null) {
				ensureDelegateIsNotLeader(connection, forceId, oldId);
				try (PreparedStatement statement = connection.prepareStatement(
						"DELETE FROM DELEGATES WHERE FORCE_ID = ? AND DISCORD_ID = ? AND IS_LEADER = 0")) {
					statement.setLong(1, forceId);
					statement.setString(2, oldId);
					if (statement.executeUpdate() == 0) {
						throw new DatabaseManagerException("That delegate is not assigned to this force.");
					}
				}
			}
			if (newId != null) {
				if (oldId == null) {
					ensureDelegateCapacity(connection, forceId);
				}
				try (PreparedStatement statement = connection.prepareStatement(
						"INSERT INTO DELEGATES (DISCORD_ID, FORCE_ID, IS_LEADER) VALUES (?, ?, 0)")) {
					statement.setString(1, newId);
					statement.setLong(2, forceId);
					statement.executeUpdate();
				}
			}
			return null;
		});
	}

	public void transferLeadership(long forceId, String newLeaderDiscordId, boolean removePreviousLeader)
			throws DatabaseManagerException {
		String newLeaderId = normalizeDiscordId(newLeaderDiscordId, "New leader Discord ID");
		inTransaction(connection -> {
			String previousLeaderId = findLeader(connection, forceId);
			if (previousLeaderId == null) {
				throw new DatabaseManagerException("The force has no recorded leader.");
			}
			if (previousLeaderId.equals(newLeaderId)) {
				throw new DatabaseManagerException("That member is already this force's leader.");
			}
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE DELEGATES SET IS_LEADER = 0 WHERE FORCE_ID = ? AND DISCORD_ID = ? AND IS_LEADER = 1")) {
				statement.setLong(1, forceId);
				statement.setString(2, previousLeaderId);
				statement.executeUpdate();
			}
			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE DELEGATES SET IS_LEADER = 1 WHERE FORCE_ID = ? AND DISCORD_ID = ?")) {
				statement.setLong(1, forceId);
				statement.setString(2, newLeaderId);
				if (statement.executeUpdate() == 0) {
					throw new DatabaseManagerException("The new leader must already be a delegate of this force.");
				}
			}
			if (removePreviousLeader) {
				try (PreparedStatement statement = connection.prepareStatement(
						"DELETE FROM DELEGATES WHERE FORCE_ID = ? AND DISCORD_ID = ?")) {
					statement.setLong(1, forceId);
					statement.setString(2, previousLeaderId);
					statement.executeUpdate();
				}
			}
			return null;
		});
	}

	public void addTag(long forceId, String tag) throws DatabaseManagerException {
		String normalizedTag = normalizeRequired(tag, "Tag", 64);
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			try (PreparedStatement statement = connection.prepareStatement(
					"INSERT INTO FORCE_TAGS (FORCE_ID, TAG) VALUES (?, ?)")) {
				statement.setLong(1, forceId);
				statement.setString(2, normalizedTag);
				statement.executeUpdate();
			}
			return null;
		});
	}

	public void removeTag(long forceId, String tag) throws DatabaseManagerException {
		removeOwnedValue("FORCE_TAGS", "TAG", forceId, normalizeRequired(tag, "Tag", 64), "Tag");
	}

	public void addTerritory(long forceId, String territory) throws DatabaseManagerException {
		String normalizedTerritory = normalizeRequired(territory, "Territory name", 128);
		inTransaction(connection -> {
			ensureForceExists(connection, forceId);
			try (PreparedStatement statement = connection.prepareStatement(
					"INSERT INTO TERRITORIES (FORCE_ID, TERRITORY_NAME) VALUES (?, ?)")) {
				statement.setLong(1, forceId);
				statement.setString(2, normalizedTerritory);
				statement.executeUpdate();
			}
			return null;
		});
	}

	public void removeTerritory(long forceId, String territory) throws DatabaseManagerException {
		removeOwnedValue("TERRITORIES", "TERRITORY_NAME", forceId,
				normalizeRequired(territory, "Territory name", 128), "Territory");
	}

	private void removeOwnedValue(String table, String column, long forceId, String value, String label)
			throws DatabaseManagerException {
		inTransaction(connection -> {
			try (PreparedStatement statement = connection.prepareStatement(
					"DELETE FROM " + table + " WHERE FORCE_ID = ? AND " + column + " = ?")) {
				statement.setLong(1, forceId);
				statement.setString(2, value);
				if (statement.executeUpdate() == 0) {
					throw new DatabaseManagerException(label + " is not assigned to this force.");
				}
			}
			return null;
		});
	}

	private static void loadNames(Connection connection, String query, String valueColumn,
			Map<Long, List<String>> values) throws SQLException {
		try (Statement statement = connection.createStatement(); ResultSet resultSet = statement.executeQuery(query)) {
			while (resultSet.next()) {
				values.computeIfAbsent(resultSet.getLong("FORCE_ID"), ignored -> new ArrayList<>())
						.add(resultSet.getString(valueColumn));
			}
		}
	}

	private static void ensureForceIdentityAvailable(Connection connection, String acronym, String name, Long exceptId)
			throws SQLException, DatabaseManagerException {
		if (acronym != null && existsForceValue(connection, "FORCE_ACRONYM", acronym, exceptId)) {
			throw new DatabaseManagerException("That force acronym is already in use.");
		}
		if (name != null && existsForceValue(connection, "FORCE_NAME", name, exceptId)) {
			throw new DatabaseManagerException("That force name is already in use.");
		}
	}

	private static void ensureColorAvailable(Connection connection, String color, Long exceptId)
			throws SQLException, DatabaseManagerException {
		if (existsForceValue(connection, "MAP_COLOR", color, exceptId)) {
			throw new DatabaseManagerException("That map color is already assigned to another force.");
		}
	}

	private static boolean existsForceValue(Connection connection, String column, String value, Long exceptId)
			throws SQLException {
		String query = "SELECT 1 FROM FORCES WHERE UPPER(" + column + ") = UPPER(?)"
				+ (exceptId == null ? "" : " AND FORCE_ID <> ?");
		try (PreparedStatement statement = connection.prepareStatement(query)) {
			statement.setString(1, value);
			if (exceptId != null) {
				statement.setLong(2, exceptId);
			}
			try (ResultSet resultSet = statement.executeQuery()) {
				return resultSet.next();
			}
		}
	}

	private static void ensureForceExists(Connection connection, long forceId)
			throws SQLException, DatabaseManagerException {
		try (PreparedStatement statement = connection.prepareStatement("SELECT 1 FROM FORCES WHERE FORCE_ID = ?")) {
			statement.setLong(1, forceId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					throw new DatabaseManagerException("Force not found.");
				}
			}
		}
	}

	private static void ensureDelegateIsNotLeader(Connection connection, long forceId, String discordId)
			throws SQLException, DatabaseManagerException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT IS_LEADER FROM DELEGATES WHERE FORCE_ID = ? AND DISCORD_ID = ?")) {
			statement.setLong(1, forceId);
			statement.setString(2, discordId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					throw new DatabaseManagerException("That delegate is not assigned to this force.");
				}
				if (resultSet.getInt("IS_LEADER") == 1) {
					throw new DatabaseManagerException("Transfer leadership before removing the force leader.");
				}
			}
		}
	}

	private static void ensureDelegateCapacity(Connection connection, long forceId)
			throws SQLException, DatabaseManagerException {
		String databaseProduct = connection.getMetaData().getDatabaseProductName();
		String lockQuery = "SELECT FORCE_ID FROM FORCES WHERE FORCE_ID = ?"
				+ ("SQLite".equalsIgnoreCase(databaseProduct) ? "" : " FOR UPDATE");
		try (PreparedStatement statement = connection.prepareStatement(lockQuery)) {
			statement.setLong(1, forceId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					throw new DatabaseManagerException("Force not found.");
				}
			}
		}
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT COUNT(*) FROM DELEGATES WHERE FORCE_ID = ? AND IS_LEADER = 0")) {
			statement.setLong(1, forceId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (resultSet.next() && resultSet.getInt(1) >= MAX_DELEGATES_PER_FORCE) {
					throw new DatabaseManagerException(
							"A force can have at most three delegates in addition to its leader.");
				}
			}
		}
	}

	private static String findLeader(Connection connection, long forceId)
			throws SQLException, DatabaseManagerException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT DISCORD_ID FROM DELEGATES WHERE FORCE_ID = ? AND IS_LEADER = 1")) {
			statement.setLong(1, forceId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					ensureForceExists(connection, forceId);
					return null;
				}
				return resultSet.getString("DISCORD_ID");
			}
		}
	}

	private static long findForceId(Connection connection, String acronym)
			throws SQLException, DatabaseManagerException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT FORCE_ID FROM FORCES WHERE FORCE_ACRONYM = ?")) {
			statement.setString(1, acronym);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					throw new DatabaseManagerException("New force could not be retrieved after creation.");
				}
				return resultSet.getLong("FORCE_ID");
			}
		}
	}

	private static Force findForce(Connection connection, long forceId) throws SQLException, DatabaseManagerException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT FORCE_ID, FORCE_ACRONYM, FORCE_NAME, MAP_COLOR, MEMBER_COUNT, INVITE_INFO, FREEZE_UNTIL "
						+ "FROM FORCES WHERE FORCE_ID = ?")) {
			statement.setLong(1, forceId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					throw new DatabaseManagerException("Force not found.");
				}
				return new Force(forceId, resultSet.getString("FORCE_ACRONYM"), resultSet.getString("FORCE_NAME"),
						resultSet.getString("MAP_COLOR"), resultSet.getInt("MEMBER_COUNT"),
						resultSet.getString("INVITE_INFO"), resultSet.getLong("FREEZE_UNTIL"),
						List.of(new ForceDelegate(findLeader(connection, forceId), true)),
						List.of(), List.of());
			}
		}
	}

	private static String normalizeRequired(String value, String label, int maximumLength)
			throws DatabaseManagerException {
		if (value == null || value.isBlank()) {
			throw new DatabaseManagerException(label + " cannot be blank.");
		}
		String normalized = value.trim();
		if (normalized.length() > maximumLength) {
			throw new DatabaseManagerException(label + " cannot exceed " + maximumLength + " characters.");
		}
		return normalized;
	}

	private static String normalizeColor(String mapColor) throws DatabaseManagerException {
		String color = normalizeRequired(mapColor, "Map color", 7).toUpperCase(Locale.ROOT);
		if (!color.matches("#[0-9A-F]{6}")) {
			throw new DatabaseManagerException("Map color must use the #RRGGBB hexadecimal format.");
		}
		return color;
	}

	private static String normalizeDiscordId(String discordId, String label) throws DatabaseManagerException {
		String normalized = normalizeRequired(discordId, label, 20);
		if (!normalized.matches("[0-9]+")) {
			throw new DatabaseManagerException(label + " must be a numeric Discord ID.");
		}
		return normalized;
	}

	private static void validateMemberCount(int memberCount) throws DatabaseManagerException {
		if (memberCount < 0) {
			throw new DatabaseManagerException("Member count cannot be negative.");
		}
	}

	private <T> T inTransaction(TransactionWork<T> work) throws DatabaseManagerException {
		try (Connection connection = databaseManager.openConnection()) {
			connection.setAutoCommit(false);
			try {
				T result = work.execute(connection);
				connection.commit();
				return result;
			} catch (SQLException | DatabaseManagerException e) {
				try {
					connection.rollback();
				} catch (SQLException rollbackException) {
					e.addSuppressed(rollbackException);
				}
				throw e;
			}
		} catch (SQLException e) {
			if (isConstraintViolation(e)) {
				throw new DatabaseManagerException(
						"A unique or relationship constraint was violated. Check for duplicate values and valid force assignments.",
						e);
			}
			throw new DatabaseManagerException("Force database operation failed", e);
		}
	}

	private static boolean isConstraintViolation(SQLException exception) {
		SQLException current = exception;
		while (current != null) {
			if (current.getErrorCode() == 19 || current.getErrorCode() == 1
					|| current.getSQLState() != null && current.getSQLState().startsWith("23")) {
				return true;
			}
			current = current.getNextException();
		}
		return false;
	}

	@FunctionalInterface
	private interface TransactionWork<T> {
		T execute(Connection connection) throws SQLException, DatabaseManagerException;
	}
}
