package com.splitixy.service;

import javax.sql.DataSource;
import java.sql.*;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.InitializingBean;

/** Runs after Hibernate creates the nullable mapping. MySQL DDL implicitly commits,
 * so each step can resume after interruption and the lock is connection-scoped. */
@Component
@DependsOn("entityManagerFactory")
public class SplitixyIdSchema implements InitializingBean {
    private final DataSource dataSource;

    public SplitixyIdSchema(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement sql = connection.createStatement()) {
            String lock = "SHA2(CONCAT(DATABASE(), ' splitixy ids'), 256)";
            if (scalar(sql, "SELECT GET_LOCK(" + lock + ", 60)") != 1) {
                throw new SQLException("Timed out waiting for Splitixy ID migration");
            }
            try {
                migrate(sql);
            } finally {
                sql.execute("SELECT RELEASE_LOCK(" + lock + ")");
            }
        }
    }

    private void migrate(Statement sql) throws SQLException {
        if (scalar(sql, """
                SELECT COUNT(*) FROM users WHERE splitixy_id IS NOT NULL AND
                (NOT REGEXP_LIKE(splitixy_id, '^SPX-[0-9]{6}$', 'c') OR splitixy_id='SPX-000000')
                """) != 0) {
            throw new SQLException("An existing Splitixy ID is invalid. Review it before migration.");
        }
        sql.executeUpdate("CREATE TABLE IF NOT EXISTS splitixy_id_sequence (slot INT PRIMARY KEY, last_id INT NOT NULL) ENGINE=InnoDB");
        sql.executeUpdate("""
                INSERT INTO splitixy_id_sequence (slot, last_id)
                SELECT 1, COALESCE(MAX(CAST(SUBSTRING(splitixy_id, 5) AS UNSIGNED)), 0) FROM users
                ON DUPLICATE KEY UPDATE last_id = GREATEST(last_id, VALUES(last_id))
                """);
        if (scalar(sql, "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name='assign_splitixy_id'") == 0) {
            sql.executeUpdate("""
                    CREATE TRIGGER assign_splitixy_id BEFORE INSERT ON users FOR EACH ROW
                    BEGIN
                      DECLARE allocated INT;
                      UPDATE splitixy_id_sequence SET last_id=last_id+1 WHERE slot=1 AND last_id<999999;
                      IF ROW_COUNT() <> 1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Splitixy ID capacity exhausted'; END IF;
                      SELECT last_id INTO allocated FROM splitixy_id_sequence WHERE slot=1;
                      SET NEW.splitixy_id=CONCAT('SPX-', LPAD(allocated, 6, '0'));
                    END
                    """);
        }
        backfill(sql);
        if (scalar(sql, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='users' AND column_name='splitixy_id' AND is_nullable='YES'") > 0) {
            sql.executeUpdate("ALTER TABLE users MODIFY splitixy_id VARCHAR(10) NOT NULL DEFAULT ''");
        }
        if (scalar(sql, "SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='users' AND index_name='uk_users_splitixy_id' AND non_unique=0") == 0) {
            sql.executeUpdate("ALTER TABLE users ADD CONSTRAINT uk_users_splitixy_id UNIQUE (splitixy_id)");
        }
    }

    private static void backfill(Statement sql) throws SQLException {
        Connection connection = sql.getConnection();
        connection.setAutoCommit(false);
        try {
            long start = scalar(sql, "SELECT last_id FROM splitixy_id_sequence WHERE slot=1 FOR UPDATE");
            long missing = scalar(sql, "SELECT COUNT(*) FROM users WHERE splitixy_id IS NULL");
            if (start + missing > 999999) throw new SQLException("Splitixy ID capacity exhausted");
            if (missing > 0) {
                sql.executeUpdate("""
                        UPDATE users u JOIN (
                          SELECT user_id, ROW_NUMBER() OVER (ORDER BY user_id) AS n FROM users WHERE splitixy_id IS NULL
                        ) pending ON pending.user_id=u.user_id
                        SET u.splitixy_id=CONCAT('SPX-', LPAD(%d + pending.n, 6, '0')) WHERE u.splitixy_id IS NULL
                        """.formatted(start));
                sql.executeUpdate("UPDATE splitixy_id_sequence SET last_id=" + (start + missing) + " WHERE slot=1");
            }
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static long scalar(Statement sql, String query) throws SQLException {
        try (ResultSet result = sql.executeQuery(query)) {
            result.next();
            return result.getLong(1);
        }
    }
}
