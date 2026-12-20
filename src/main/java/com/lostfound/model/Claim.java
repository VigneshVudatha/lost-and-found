package com.lostfound.model;

import java.sql.Timestamp;

/**
 * Represents a claim request stored in the {@code claims} table.
 */
public class Claim {

    private long id;
    private long itemId;
    private long claimantId;
    private String status;
    private Timestamp createdAt;
    private Timestamp updatedAt;

    public Claim() {
    }

    public Claim(long id, long itemId, long claimantId, String status,
                 Timestamp createdAt, Timestamp updatedAt) {
        this.id = id;
        this.itemId = itemId;
        this.claimantId = claimantId;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getItemId() {
        return itemId;
    }

    public void setItemId(long itemId) {
        this.itemId = itemId;
    }

    public long getClaimantId() {
        return claimantId;
    }

    public void setClaimantId(long claimantId) {
        this.claimantId = claimantId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Timestamp getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Timestamp createdAt) {
        this.createdAt = createdAt;
    }

    public Timestamp getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Timestamp updatedAt) {
        this.updatedAt = updatedAt;
    }
}
