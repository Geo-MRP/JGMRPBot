/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.forceManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManagerSQLite;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;

class ForceRepositoryTest {

	@TempDir
	Path temporaryDirectory;

	private ForceRepository repository;

	@BeforeEach
	void setUp() throws Exception {
		Path databasePath = temporaryDirectory.resolve("forces.db");
		DatabaseManagerSQLite databaseManager = new DatabaseManagerSQLite(databasePath.toString());
		try (InputStream schemaStream = getClass().getResourceAsStream("/db/schema.sql")) {
			String schema = new String(schemaStream.readAllBytes(), StandardCharsets.UTF_8);
			try (var connection = databaseManager.openConnection(); var statement = connection.createStatement()) {
				for (String sql : schema.split(";")) {
					if (!sql.isBlank()) {
						statement.execute(sql);
					}
				}
			}
		}
		repository = new ForceRepository(databaseManager);
	}

	@Test
	void createForce_shouldNormalizeValuesAndEnforceUniqueFields() throws Exception {
		Force force = repository.createForce(" baf ", "Belgian Air Force", "#Ff7F00", "Join at discord.gg/baf", 12,
				"1001");

		assertEquals("BAF", force.acronym());
		assertEquals("#FF7F00", force.mapColor());
		assertEquals("Join at discord.gg/baf", force.inviteInfo());
		assertEquals(12, force.memberCount());
		assertEquals(0, force.freezeUntilEpochSeconds());
		assertEquals("1001", force.getLeaderDiscordId());
		assertThrows(DatabaseManagerException.class,
				() -> repository.createForce("BAF", "Different Name", "#000000", "Invite", 1, "1002"));
		assertThrows(DatabaseManagerException.class,
				() -> repository.createForce("OTHER", "Other Force", "not-a-color", "Invite", 1, "1002"));
	}

	@Test
	void delegateLeadershipTagAndTerritoryChanges_shouldPersist() throws Exception {
		Force force = repository.createForce("IRF", "Iberian Union", "#7781BF", "Join the force", 20, "2001");
		repository.updateDelegate(force.id(), null, "2002");
		repository.transferLeadership(force.id(), "2002", true);
		repository.addTag(force.id(), "[IRG]");
		repository.addTerritory(force.id(), "Spain");

		Force updated = repository.getForceByAcronym("irf").orElseThrow();
		assertEquals("2002", updated.getLeaderDiscordId());
		assertEquals(1, updated.delegates().size());
		assertEquals("[IRG]", updated.tags().getFirst());
		assertEquals("Spain", updated.territories().getFirst());

		repository.removeTag(force.id(), "[IRG]");
		repository.removeTerritory(force.id(), "Spain");
		assertTrue(repository.getForceByAcronym("IRF").orElseThrow().tags().isEmpty());
		assertTrue(repository.getForceByAcronym("IRF").orElseThrow().territories().isEmpty());
	}

	@Test
	void leadershipTransfer_requiresAnExistingDelegateAndKeepsTheOldLeaderOnFailure() throws Exception {
		Force force = repository.createForce("BAF", "Belgian Air Force", "#Ff7F00", "Invite", 10, "2501");

		assertThrows(DatabaseManagerException.class, () -> repository.transferLeadership(force.id(), "2502", false));
		assertEquals("2501", repository.getForceByAcronym("BAF").orElseThrow().getLeaderDiscordId());
	}

	@Test
	void memberInviteAndFreezeMetadata_shouldUpdateAndUnfreeze() throws Exception {
		Force force = repository.createForce("IRF", "Iberian Union", "#7781BF", "Invite old", 10, "2601");
		repository.updateMemberCount(force.id(), 18);
		repository.updateInviteInfo(force.id(), "Join via https://example.test/invite");
		repository.updateFreezeDuration(force.id(), 2);

		Force updated = repository.getForceByAcronym("IRF").orElseThrow();
		assertEquals(18, updated.memberCount());
		assertEquals("Join via https://example.test/invite", updated.inviteInfo());
		assertTrue(updated.freezeUntilEpochSeconds() > Instant.now().getEpochSecond());

		repository.updateFreezeDuration(force.id(), 0);
		assertEquals(0, repository.getForceByAcronym("IRF").orElseThrow().freezeUntilEpochSeconds());
		assertThrows(DatabaseManagerException.class, () -> repository.updateMemberCount(force.id(), -1));
		assertThrows(DatabaseManagerException.class, () -> repository.updateFreezeDuration(force.id(), -1));
	}

	@Test
	void sqliteMigration_shouldBackfillMetadataForExistingForces() throws Exception {
		Path legacyDatabasePath = temporaryDirectory.resolve("legacy-forces.db");
		DatabaseManagerSQLite legacyDatabaseManager = new DatabaseManagerSQLite(legacyDatabasePath.toString());
		try (var connection = legacyDatabaseManager.openConnection(); var statement = connection.createStatement()) {
			statement.execute("CREATE TABLE FORCES (FORCE_ID INTEGER PRIMARY KEY, FORCE_ACRONYM TEXT, "
					+ "FORCE_NAME TEXT, MAP_COLOR TEXT)");
			statement.execute("INSERT INTO FORCES VALUES (1, 'BAF', 'Belgian Air Force', '#FF7F00')");
		}

		try (InputStream migrationStream = getClass().getResourceAsStream("/db/migrations/force-metadata-sqlite.sql")) {
			String migration = new String(migrationStream.readAllBytes(), StandardCharsets.UTF_8);
			try (var connection = legacyDatabaseManager.openConnection();
					var statement = connection.createStatement()) {
				for (String sql : migration.split(";")) {
					if (!sql.isBlank()) {
						statement.execute(sql);
					}
				}
			}
		}
		try (var connection = legacyDatabaseManager.openConnection();
				var statement = connection.createStatement();
				var resultSet = statement.executeQuery(
						"SELECT MEMBER_COUNT, INVITE_INFO, FREEZE_UNTIL FROM FORCES WHERE FORCE_ID = 1")) {
			assertTrue(resultSet.next());
			assertEquals(0, resultSet.getInt("MEMBER_COUNT"));
			assertEquals("Not provided", resultSet.getString("INVITE_INFO"));
			assertEquals(0, resultSet.getLong("FREEZE_UNTIL"));
		}
	}

	@Test
	void delegateLimit_allowsThreeAndSupportsReplacement() throws Exception {
		Force force = repository.createForce("BAF", "Belgian Air Force", "#Ff7F00", "Invite", 10, "2751");
		repository.updateDelegate(force.id(), null, "2752");
		repository.updateDelegate(force.id(), null, "2753");
		repository.updateDelegate(force.id(), null, "2754");

		assertThrows(DatabaseManagerException.class, () -> repository.updateDelegate(force.id(), null, "2755"));
		repository.updateDelegate(force.id(), "2752", "2755");
		assertEquals(4, repository.getForceByAcronym("BAF").orElseThrow().delegates().size());
	}

	@Test
	void territoryAndColorUniqueness_shouldBeEnforcedAcrossForces() throws Exception {
		Force first = repository.createForce("BAF", "Belgian Air Force", "#Ff7F00", "Invite", 10, "3001");
		Force second = repository.createForce("IRF", "Iberian Union", "#7781BF", "Invite", 20, "3002");
		repository.addTerritory(first.id(), "Belgium");
		assertThrows(DatabaseManagerException.class, () -> repository.addTerritory(second.id(), "Belgium"));
		assertThrows(DatabaseManagerException.class, () -> repository.updateMapColor(second.id(), "#FF7F00"));
	}

	@Test
	void deleteForce_shouldCascadeToRelatedRows() throws Exception {
		Force force = repository.createForce("BAF", "Belgian Air Force", "#Ff7F00", "Invite", 10, "4001");
		repository.updateDelegate(force.id(), null, "4002");
		repository.addTag(force.id(), "[BAF]");
		repository.addTerritory(force.id(), "Belgium");
		repository.deleteForce(force.id());

		assertFalse(repository.getForceByAcronym("BAF").isPresent());
		assertTrue(repository.getAllForces().isEmpty());
	}
}
