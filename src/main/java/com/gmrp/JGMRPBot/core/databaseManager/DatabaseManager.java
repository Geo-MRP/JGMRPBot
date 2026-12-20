/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.databaseManager;

import java.sql.Connection;

import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;

/**
 * Database access point. Implementations exist for Oracle (UCP), PostgreSQL,
 * and SQLite. Designed for constructor-based dependency injection.
 */
public interface DatabaseManager extends AutoCloseable {

	/**
	 * Simple connectivity check. Useful at startup or in tests.
	 */
	boolean testConnection();

	/**
	 * Opens a database connection for a repository operation. The caller owns the
	 * returned connection and must close it.
	 */
	Connection openConnection() throws DatabaseManagerException;

	/**
	 * Releases any resources (e.g. Oracle connection pool). No-op for PostgreSQL
	 * and SQLite.
	 */
	@Override
	void close();

	/**
	 * Get the value of a specific configuration key
	 */
	String getConfigKey(String key) throws DatabaseManagerException;
}
