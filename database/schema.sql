-- =====================================================================
-- Lost & Found Java Web Application — MySQL 8.x+ Database Schema
-- Phase 3 Foundation: Exactly 3 tables (users, items, claims)
-- Character Set: utf8mb4 / Collation: utf8mb4_unicode_ci
-- =====================================================================

CREATE DATABASE IF NOT EXISTS lost_and_found
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE lost_and_found;

-- ---------------------------------------------------------------------
-- 1. users
-- Stores registered user accounts and persistent reward points.
-- Passwords MUST be stored as strong hashes (e.g., BCrypt), never plaintext.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name          VARCHAR(100)    NOT NULL,
    email         VARCHAR(255)    NOT NULL,
    password_hash VARCHAR(255)    NOT NULL,
    points        INT             NOT NULL DEFAULT 0,
    created_at    TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    UNIQUE KEY uq_users_email (email),
    CONSTRAINT chk_users_points_non_negative CHECK (points >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------
-- 2. items
-- Stores LOST and FOUND item reports.
-- Includes `contact` (required phone/contact field from original app).
-- Map coordinates are validated within standard WGS-84 bounds.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS items (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     BIGINT UNSIGNED NOT NULL,
    title       VARCHAR(150)    NOT NULL,
    description TEXT            NULL,
    item_type   ENUM('LOST', 'FOUND') NOT NULL,
    category    VARCHAR(100)    NOT NULL,
    location    VARCHAR(255)    NOT NULL,
    contact     VARCHAR(50)     NOT NULL,
    latitude    DECIMAL(10, 7)  NOT NULL,
    longitude   DECIMAL(10, 7)  NOT NULL,
    image_path  VARCHAR(500)    NULL,
    status      ENUM('OPEN', 'CLAIMED', 'RESOLVED') NOT NULL DEFAULT 'OPEN',
    created_at  TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    KEY idx_items_user_id (user_id),
    KEY idx_items_type_status_created (item_type, status, created_at),
    KEY idx_items_category (category),

    CONSTRAINT fk_items_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE CASCADE,
    CONSTRAINT chk_items_latitude  CHECK (latitude BETWEEN -90.0000000 AND 90.0000000),
    CONSTRAINT chk_items_longitude CHECK (longitude BETWEEN -180.0000000 AND 180.0000000)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------------
-- 3. claims
-- Stores claim requests against items.
--
-- Reward-point rule (preserved from original app):
--   Approving a claim awards +10 points inside a single JDBC transaction
--   (see ClaimDAO.approveClaim).
--
-- Integrity guarantees (VIRTUAL generated columns avoid MySQL's ERROR 1215
-- restriction with STORED columns + ON DELETE CASCADE):
--   1. uq_claims_active_item_claimant:
--      Prevents duplicate PENDING or APPROVED claims for the same item by
--      the same claimant, while allowing a new claim if a prior one was REJECTED.
--   2. uq_claims_one_approved_per_item:
--      Guarantees at most one APPROVED claim can ever exist per item.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS claims (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    item_id       BIGINT UNSIGNED NOT NULL,
    claimant_id   BIGINT UNSIGNED NOT NULL,
    status        ENUM('PENDING', 'APPROVED', 'REJECTED') NOT NULL DEFAULT 'PENDING',
    created_at    TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    -- Virtual flags depending only on `status` (safe with ON DELETE CASCADE on FKs)
    active_flag   TINYINT GENERATED ALWAYS AS (
        CASE WHEN status IN ('PENDING', 'APPROVED') THEN 1 ELSE NULL END
    ) VIRTUAL,
    approved_flag TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'APPROVED' THEN 1 ELSE NULL END
    ) VIRTUAL,

    PRIMARY KEY (id),
    KEY idx_claims_item_status (item_id, status),
    KEY idx_claims_claimant_id (claimant_id),
    UNIQUE KEY uq_claims_active_item_claimant (item_id, claimant_id, active_flag),
    UNIQUE KEY uq_claims_one_approved_per_item (item_id, approved_flag),

    CONSTRAINT fk_claims_item
        FOREIGN KEY (item_id) REFERENCES items (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_claims_claimant
        FOREIGN KEY (claimant_id) REFERENCES users (id)
        ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
