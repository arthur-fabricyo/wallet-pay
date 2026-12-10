package ElFabrica.Wallet_pay.common.worker;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Component;

/**
 * Runs a job on at most one application instance at a time, using a PostgreSQL session advisory lock keyed by the job
 * name. The lock lives on a dedicated connection held for the job's duration, so it is released even if the instance
 * dies (the database closes the session). An instance that does not get the lock skips the run.
 */
@Component
public class SingleInstanceJobLock {

    /** Namespace for this application's advisory locks (first key of the two-key form). */
    static final int LOCK_NAMESPACE = 0x57504159; // "WPAY"

    private static final Logger log = LoggerFactory.getLogger(SingleInstanceJobLock.class);

    private final DataSource dataSource;

    public SingleInstanceJobLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** Runs {@code job} if no other instance is running the job with this name. Returns whether it ran. */
    public boolean runExclusively(String jobName, Runnable job) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            if (!call(connection, "select pg_try_advisory_lock(?, hashtext(?))", jobName)) {
                log.info("Job {} skipped: already running on another instance", jobName);
                return false;
            }
            try {
                job.run();
                return true;
            } finally {
                call(connection, "select pg_advisory_unlock(?, hashtext(?))", jobName);
            }
        } catch (SQLException e) {
            throw new DataAccessResourceFailureException("Could not take the lock for job " + jobName, e);
        }
    }

    private static boolean call(Connection connection, String sql, String jobName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, LOCK_NAMESPACE);
            statement.setString(2, jobName);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }
}
