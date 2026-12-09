/*
 * Copyright (c) 2021 FabricMC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.fabricmc.discord.bot.database;

import java.sql.Connection;
import java.sql.SQLException;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

public final class Database {
	static final int currentVersion = 12;

	private static final int preparedStatementCacheSize = 250;
	private static final int preparedStatementCacheSqlLimit = 2048;
	private static final int busyTimeoutMs = 10_000;

	private final HikariDataSource dataSource;

	public Database(String url) {
		HikariConfig config = new HikariConfig();
		config.setJdbcUrl(url);
		config.addDataSourceProperty("cachePrepStmts", "true");
		config.addDataSourceProperty("prepStmtCacheSize", Integer.toString(preparedStatementCacheSize));
		config.addDataSourceProperty("prepStmtCacheSqlLimit", Integer.toString(preparedStatementCacheSqlLimit));
		config.addDataSourceProperty("noAccessToProcedureBodies", "true");
		config.addDataSourceProperty("busy_timeout", Integer.toString(busyTimeoutMs));

		dataSource = new HikariDataSource(config);

		DbMigration.run(this);

		Runtime.getRuntime().addShutdownHook(new Thread() {
			@Override
			public void run() {
				dataSource.close();
			}
		});
	}

	public Connection getConnection() throws SQLException {
		return dataSource.getConnection();
	}

	public void close() {
		dataSource.close();
	}

	public static void runInTransaction(Connection conn, SqlRunnable impl) throws SQLException {
		runInTransaction(conn, () -> {
			impl.run();
			return null;
		});
	}

	public static <T> T runInTransaction(Connection conn, SqlCallable<T> impl) throws SQLException {
		boolean prev = conn.getAutoCommit();
		conn.setAutoCommit(false);
		SQLiteException exc = null;

		for (int attempt = 0; attempt < 5; attempt++) {
			try {
				T ret = impl.call();
				conn.commit();
				conn.setAutoCommit(prev);

				return ret;
			} catch (SQLiteException e) {
				if ((e.getResultCode().code & 0xff) == SQLiteErrorCode.SQLITE_BUSY.code) {
					conn.rollback();
					exc = e;
					continue;
				}

				throw e;
			}
		}

		throw exc;
	}

	@FunctionalInterface
	public interface SqlRunnable {
		void run() throws SQLException;
	}

	@FunctionalInterface
	public interface SqlCallable<T> {
		T call() throws SQLException;
	}
}
