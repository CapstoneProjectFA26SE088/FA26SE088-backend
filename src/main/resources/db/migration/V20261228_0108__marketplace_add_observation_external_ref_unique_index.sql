-- ============================================================================
-- Migration: V20261228_0108__marketplace_add_observation_external_ref_unique_index.sql
-- Domain:    marketplace
-- Generated: 2026-12-28 01:08:00
-- Note:      PostgreSQL 18. Wave 3: Partial unique index for idempotent external
--            market observation ingestion by (source_type, external_ref).
-- ============================================================================

CREATE UNIQUE INDEX uq_mpo_source_external_ref
    ON market_price_observations (source_type, external_ref)
    WHERE external_ref IS NOT NULL;
