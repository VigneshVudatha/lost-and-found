package com.lostfound.dao;

import com.lostfound.model.Claim;
import com.lostfound.util.DBConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC Data Access Object for the {@code claims} table.
 *
 * Preserves the original application's reward-point rule (+10 points on claim
 * approval) and executes approval inside a single JDBC transaction:
 * <ul>
 *   <li>{@code LOST} item: the approved claimant (finder) receives +10 points.</li>
 *   <li>{@code FOUND} item: the original item poster (finder) receives +10 points.</li>
 * </ul>
 * Strict lock ordering ({@code items} row locked before {@code claims} rows)
 * prevents both competing approvals and InnoDB deadlocks.
 */
public class ClaimDAO {

    public static final int REWARD_POINTS = 10;

    private static final String BASE_SELECT =
            "SELECT id, item_id, claimant_id, status, created_at, updated_at FROM claims ";

    private static final String INSERT_CLAIM_IF_OPEN =
            "INSERT INTO claims (item_id, claimant_id, status) "
            + "SELECT i.id, ?, 'PENDING' FROM items i "
            + "WHERE i.id = ? AND i.user_id <> ? AND i.status = 'OPEN'";

    private static final String SELECT_ITEM_ID_BY_CLAIM =
            "SELECT item_id FROM claims WHERE id = ?";

    private static final String SELECT_BY_ID = BASE_SELECT + "WHERE id = ?";
    private static final String SELECT_BY_ITEM = BASE_SELECT + "WHERE item_id = ? ORDER BY created_at DESC";
    private static final String SELECT_PENDING_BY_ITEM =
            BASE_SELECT + "WHERE item_id = ? AND status = 'PENDING' ORDER BY created_at ASC";
    private static final String SELECT_BY_CLAIMANT =
            BASE_SELECT + "WHERE claimant_id = ? ORDER BY created_at DESC";

    private static final String CHECK_ACTIVE_CLAIM =
            "SELECT 1 FROM claims WHERE item_id = ? AND claimant_id = ? "
            + "AND status IN ('PENDING', 'APPROVED') LIMIT 1";

    private static final String LOCK_ITEM =
            "SELECT user_id, item_type, status FROM items WHERE id = ? FOR UPDATE";

    private static final String LOCK_CLAIM =
            "SELECT claimant_id, status FROM claims WHERE id = ? AND item_id = ? FOR UPDATE";

    private static final String APPROVE_CLAIM =
            "UPDATE claims SET status = 'APPROVED' WHERE id = ? AND status = 'PENDING'";

    private static final String REJECT_OTHER_PENDING =
            "UPDATE claims SET status = 'REJECTED' "
            + "WHERE item_id = ? AND id <> ? AND status = 'PENDING'";

    private static final String RESOLVE_ITEM =
            "UPDATE items SET status = 'RESOLVED' WHERE id = ? AND status = 'OPEN'";

    private static final String AWARD_POINTS =
            "UPDATE users SET points = points + ? WHERE id = ?";

    private static final String REJECT_CLAIM_OWNED =
            "UPDATE claims c INNER JOIN items i ON c.item_id = i.id "
            + "SET c.status = 'REJECTED' "
            + "WHERE c.id = ? AND i.user_id = ? AND c.status = 'PENDING'";

    /**
     * Inserts a new PENDING claim only if the target item exists, is OPEN,
     * and does not belong to the claimant (blocks self-claims).
     */
    public long createClaim(long itemId, long claimantId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(INSERT_CLAIM_IF_OPEN, Statement.RETURN_GENERATED_KEYS)) {

            ps.setLong(1, claimantId);
            ps.setLong(2, itemId);
            ps.setLong(3, claimantId);

            int inserted = ps.executeUpdate();
            if (inserted != 1) {
                throw new SQLException(
                        "Cannot create claim: item does not exist, is not OPEN, or belongs to the claimant.");
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
            throw new SQLException("Creating claim failed, no generated ID returned.");
        }
    }

    public Optional<Claim> findById(long id) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_BY_ID)) {

            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapClaim(rs));
                }
                return Optional.empty();
            }
        }
    }

    public List<Claim> findByItemId(long itemId) throws SQLException {
        return queryListByLong(SELECT_BY_ITEM, itemId);
    }

    public List<Claim> findPendingByItemId(long itemId) throws SQLException {
        return queryListByLong(SELECT_PENDING_BY_ITEM, itemId);
    }

    public List<Claim> findByClaimantId(long claimantId) throws SQLException {
        return queryListByLong(SELECT_BY_CLAIMANT, claimantId);
    }

    public boolean hasActiveClaim(long itemId, long claimantId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(CHECK_ACTIVE_CLAIM)) {

            ps.setLong(1, itemId);
            ps.setLong(2, claimantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Approves a pending claim atomically inside a single JDBC transaction:
     * <ol>
     *   <li>Looks up the parent {@code item_id} for the claim.</li>
     *   <li>Locks the parent {@code items} row FIRST (prevents deadlocks between competing approvals).</li>
     *   <li>Locks the target {@code claims} row and verifies ownership, non-self-claim,
     *       {@code PENDING} claim status, and {@code OPEN} item status.</li>
     *   <li>Derives the reward recipient strictly from {@code items.item_type}:
     *       {@code LOST} &rarr; {@code claimantId}; {@code FOUND} &rarr; {@code ownerId}.</li>
     *   <li>Approves this claim, rejects competing {@code PENDING} claims, marks the item
     *       {@code RESOLVED}, and awards {@value #REWARD_POINTS} points.</li>
     * </ol>
     *
     * @param claimId        claim to approve
     * @param approverUserId user performing approval (must match {@code items.user_id})
     * @return {@code true} if approved and committed, {@code false} if any precondition failed
     */
    public boolean approveClaim(long claimId, long approverUserId) throws SQLException {
        Connection conn = null;
        boolean previousAutoCommit = true;

        try {
            conn = DBConnection.getConnection();
            previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            // Step 1: Resolve parent item_id without acquiring a claim row lock first
            long itemId;
            try (PreparedStatement findItemPs = conn.prepareStatement(SELECT_ITEM_ID_BY_CLAIM)) {
                findItemPs.setLong(1, claimId);
                try (ResultSet rs = findItemPs.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    itemId = rs.getLong("item_id");
                }
            }

            // Step 2: Lock parent item row FIRST (strict lock order: items -> claims)
            long ownerId;
            String itemType;
            String itemStatus;
            try (PreparedStatement lockItemPs = conn.prepareStatement(LOCK_ITEM)) {
                lockItemPs.setLong(1, itemId);
                try (ResultSet rs = lockItemPs.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    ownerId = rs.getLong("user_id");
                    itemType = rs.getString("item_type");
                    itemStatus = rs.getString("status");
                }
            }

            if (ownerId != approverUserId || !"OPEN".equals(itemStatus)) {
                conn.rollback();
                return false;
            }

            // Step 3: Lock target claim row and verify PENDING + not a self-claim
            long claimantId;
            String claimStatus;
            try (PreparedStatement lockClaimPs = conn.prepareStatement(LOCK_CLAIM)) {
                lockClaimPs.setLong(1, claimId);
                lockClaimPs.setLong(2, itemId);
                try (ResultSet rs = lockClaimPs.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    claimantId = rs.getLong("claimant_id");
                    claimStatus = rs.getString("status");
                }
            }

            if (!"PENDING".equals(claimStatus) || claimantId == ownerId) {
                conn.rollback();
                return false;
            }

            // Step 4: Derive reward recipient strictly from item type & ownership
            final long rewardUserId;
            if ("LOST".equals(itemType)) {
                rewardUserId = claimantId;
            } else if ("FOUND".equals(itemType)) {
                rewardUserId = ownerId;
            } else {
                conn.rollback();
                return false;
            }

            try (PreparedStatement approvePs = conn.prepareStatement(APPROVE_CLAIM)) {
                approvePs.setLong(1, claimId);
                if (approvePs.executeUpdate() != 1) {
                    conn.rollback();
                    return false;
                }
            }

            try (PreparedStatement rejectOthersPs = conn.prepareStatement(REJECT_OTHER_PENDING)) {
                rejectOthersPs.setLong(1, itemId);
                rejectOthersPs.setLong(2, claimId);
                rejectOthersPs.executeUpdate();
            }

            try (PreparedStatement resolvePs = conn.prepareStatement(RESOLVE_ITEM)) {
                resolvePs.setLong(1, itemId);
                if (resolvePs.executeUpdate() != 1) {
                    conn.rollback();
                    return false;
                }
            }

            try (PreparedStatement pointsPs = conn.prepareStatement(AWARD_POINTS)) {
                pointsPs.setInt(1, REWARD_POINTS);
                pointsPs.setLong(2, rewardUserId);
                if (pointsPs.executeUpdate() != 1) {
                    conn.rollback();
                    return false;
                }
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException suppressed) {
                    e.addSuppressed(suppressed);
                }
            }
            throw e;
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException ignored) {
                    // Best-effort restore before closing
                }
                try {
                    conn.close();
                } catch (SQLException ignored) {
                    // Connection close failure should not mask primary error
                }
            }
        }
    }

    public boolean rejectClaim(long claimId, long approverUserId) throws SQLException {
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(REJECT_CLAIM_OWNED)) {

            ps.setLong(1, claimId);
            ps.setLong(2, approverUserId);
            return ps.executeUpdate() > 0;
        }
    }

    private List<Claim> queryListByLong(String sql, long param) throws SQLException {
        List<Claim> claims = new ArrayList<>();
        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    claims.add(mapClaim(rs));
                }
            }
        }
        return claims;
    }

    private Claim mapClaim(ResultSet rs) throws SQLException {
        return new Claim(
                rs.getLong("id"),
                rs.getLong("item_id"),
                rs.getLong("claimant_id"),
                rs.getString("status"),
                rs.getTimestamp("created_at"),
                rs.getTimestamp("updated_at")
        );
    }
}
