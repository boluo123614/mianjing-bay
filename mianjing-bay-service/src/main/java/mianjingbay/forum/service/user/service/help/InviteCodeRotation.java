package mianjingbay.forum.service.user.service.help;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Standalone MySQL maintenance command. No Spring application or Redis connection. */
public final class InviteCodeRotation {
    private static final String INVITE_INDEX = "uk_user_ai_invite_code";
    private static final Pattern HEX = Pattern.compile("[0-9A-Fa-f]{7,14}");
    private static final Pattern OLD_M = Pattern.compile("M[0-9A-Z]{1,13}");
    private static final String PAGE =
            "SELECT a.id, a.invite_code, p.user_ai_id IS NOT NULL "
                    + "FROM user_ai a LEFT JOIN user_ai_invite_issuance p ON p.user_ai_id = a.id "
                    + "AND p.code_digest = UNHEX(SHA2(a.invite_code, 256)) "
                    + "WHERE a.id > ? ORDER BY a.id LIMIT ?";
    private static final String REPLACE =
            "UPDATE user_ai SET invite_code = ?, update_time = update_time "
                    + "WHERE id = ? AND CAST(invite_code AS BINARY) <=> CAST(? AS BINARY)";
    private static final String RECORD =
            "INSERT INTO user_ai_invite_issuance (user_ai_id, code_digest) VALUES (?, UNHEX(SHA2(?, 256)))";

    private final InviteCodeGenerator generator = new InviteCodeGenerator();

    public static void main(String[] args) {
        try {
            boolean apply = args.length > 0 && "--apply".equals(args[0]);
            if (args.length > 3 || (args.length > 0 && !apply && !"--dry-run".equals(args[0]))) {
                throw new IllegalArgumentException();
            }
            int pageSize = args.length > 1 ? Integer.parseInt(args[1]) : 500;
            int maxBatches = args.length > 2 ? Integer.parseInt(args[2]) : Integer.MAX_VALUE;
            if (pageSize < 1 || pageSize > 10_000 || maxBatches < 1 || (!apply && args.length > 2)) {
                throw new IllegalArgumentException();
            }

            try (Connection db = DriverManager.getConnection(required("INVITE_ROTATION_JDBC_URL"),
                    required("INVITE_ROTATION_DB_USER"), System.getenv("INVITE_ROTATION_DB_PASSWORD"))) {
                db.setReadOnly(!apply);
                db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                db.setAutoCommit(false);
                new InviteCodeRotation().run(db, apply, pageSize, maxBatches);
            }
        } catch (Exception failure) {
            // SQL errors can include duplicate values or rendered parameters.
            System.err.println("rotation_error_type=" + failure.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    private void run(Connection db, boolean apply, int pageSize, int maxBatches) throws SQLException {
        long scanned = 0;
        long retained = 0;
        long pending = 0;
        long rotated = 0;
        long[] counts = new long[Format.values().length];
        BigDecimal cursor = BigDecimal.ZERO;
        boolean reachedEnd = false;
        try {
            if (apply) {
                checkWritePrerequisites(db);
            }
            int committedBatches = 0;
            while (committedBatches < maxBatches) {
                List<Row> rows = page(db, cursor, pageSize);
                if (rows.isEmpty()) {
                    reachedEnd = true;
                    break;
                }
                for (Row row : rows) {
                    Format format = classify(row.code);
                    counts[format.ordinal()]++;
                    if (format == Format.R1_FORMAT && row.verified) {
                        retained++;
                    } else {
                        pending++;
                        if (apply) {
                            rotate(db, row);
                        }
                    }
                    cursor = row.id;
                }
                scanned += rows.size();
                if (apply) {
                    db.commit();
                    if (rotated != pending) {
                        committedBatches++;
                        rotated = pending;
                        System.out.printf("scanned=%d retained=%d rotated=%d%n", scanned, retained, rotated);
                    }
                }
                if (rows.size() < pageSize) {
                    reachedEnd = true;
                    break;
                }
            }
            db.rollback(); // Dry-run keeps one read-only snapshot across all pages.
        } catch (SQLException | RuntimeException failure) {
            db.rollback();
            throw failure;
        }
        for (Format format : Format.values()) {
            System.out.printf("%s=%d%n", format, counts[format.ordinal()]);
        }
        System.out.printf("scanned=%d retained=%d pending=%d rotated=%d scan_complete=%b%n",
                scanned, retained, pending, rotated, reachedEnd);
    }

    private static void checkWritePrerequisites(Connection db) throws SQLException {
        try (Statement query = db.createStatement();
             ResultSet index = query.executeQuery("SELECT COUNT(*), "
                     + "SUM(NON_UNIQUE = 0 AND COLUMN_NAME = 'invite_code' AND SUB_PART IS NULL) "
                     + "FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                     + "AND TABLE_NAME = 'user_ai' AND INDEX_NAME = '" + INVITE_INDEX + "'")) {
            if (!index.next() || index.getInt(1) != 1 || index.getInt(2) != 1) {
                throw new IllegalStateException("Missing full-column unique invitation index");
            }
        }
    }

    private static List<Row> page(Connection db, BigDecimal after, int size) throws SQLException {
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement query = db.prepareStatement(PAGE)) {
            query.setBigDecimal(1, after);
            query.setInt(2, size);
            try (ResultSet result = query.executeQuery()) {
                while (result.next()) {
                    rows.add(new Row(result.getBigDecimal(1), result.getString(2), result.getBoolean(3)));
                }
            }
        }
        return rows;
    }

    private void rotate(Connection db, Row row) throws SQLException {
        try (PreparedStatement update = db.prepareStatement(REPLACE)) {
            for (int attempt = 0; attempt < 5; attempt++) {
                String candidate = generator.generate();
                if (candidate.equalsIgnoreCase(row.code)) {
                    continue;
                }
                update.setString(1, candidate);
                update.setBigDecimal(2, row.id);
                update.setString(3, row.code);
                try {
                    if (update.executeUpdate() != 1) {
                        throw new IllegalStateException("Invitation changed during rotation");
                    }
                } catch (SQLIntegrityConstraintViolationException conflict) {
                    if (conflict.getErrorCode() != 1062 || conflict.getMessage() == null
                            || !conflict.getMessage().contains(INVITE_INDEX)) {
                        throw conflict;
                    }
                    continue;
                }

                // Proof is replaced in the same transaction, after the conditional row update.
                try (PreparedStatement delete = db.prepareStatement(
                        "DELETE FROM user_ai_invite_issuance WHERE user_ai_id = ?")) {
                    delete.setBigDecimal(1, row.id);
                    delete.executeUpdate();
                }
                try (PreparedStatement insert = db.prepareStatement(RECORD)) {
                    insert.setBigDecimal(1, row.id);
                    insert.setString(2, candidate);
                    insert.executeUpdate();
                }
                return;
            }
        }
        throw new IllegalStateException("Could not allocate a unique invitation code");
    }

    private static Format classify(String code) {
        if (code == null) {
            return Format.NULL_CODE;
        }
        if (code.isEmpty()) {
            return Format.EMPTY_CODE;
        }
        if (code.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp))) {
            return Format.WHITESPACE;
        }
        if (InviteCodeGenerator.hasRandomFormat(code)) {
            return Format.R1_FORMAT;
        }
        if (HEX.matcher(code).matches()) {
            return Format.HISTORICAL_HEX;
        }
        return OLD_M.matcher(code).matches() ? Format.OLD_M : Format.OTHER;
    }

    private enum Format {
        NULL_CODE, EMPTY_CODE, WHITESPACE, HISTORICAL_HEX, OLD_M, R1_FORMAT, OTHER
    }

    private static final class Row {
        private final BigDecimal id;
        private final String code;
        private final boolean verified;

        private Row(BigDecimal id, String code, boolean verified) {
            this.id = id;
            this.code = code;
            this.verified = verified;
        }
    }
}
