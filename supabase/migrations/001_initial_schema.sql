-- RoastSpend V1 Supabase Schema, RLS, Triggers, and RPCs
-- Run this in your Supabase SQL Editor (Project -> SQL Editor -> New Query).

-- 1. Users table (tier is protected from client self-upgrade)
CREATE TABLE IF NOT EXISTS public.users (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    tier TEXT NOT NULL DEFAULT 'FREE' CHECK (tier IN ('FREE', 'PRO')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "users_select_own" ON public.users;
DROP POLICY IF EXISTS "users_insert_own" ON public.users;
DROP POLICY IF EXISTS "users_update_own" ON public.users;
DROP POLICY IF EXISTS "users_delete_own" ON public.users;

CREATE POLICY "users_select_own" ON public.users
    FOR SELECT USING (auth.uid() = id);

CREATE POLICY "users_insert_own" ON public.users
    FOR INSERT WITH CHECK (auth.uid() = id AND tier = 'FREE');

CREATE POLICY "users_update_own" ON public.users
    FOR UPDATE USING (auth.uid() = id) WITH CHECK (auth.uid() = id);

CREATE POLICY "users_delete_own" ON public.users
    FOR DELETE USING (auth.uid() = id);

CREATE OR REPLACE FUNCTION public.prevent_client_tier_upgrade()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.tier IS DISTINCT FROM OLD.tier AND auth.role() = 'authenticated' THEN
        RAISE EXCEPTION 'tier cannot be modified by client';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_prevent_client_tier_upgrade ON public.users;
CREATE TRIGGER trg_prevent_client_tier_upgrade
    BEFORE UPDATE ON public.users
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_client_tier_upgrade();

-- 2. Transactions table (strictly minimized: no raw text, no phone/account #, no UTR)
CREATE TABLE IF NOT EXISTS public.transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    client_tx_id TEXT NOT NULL,
    amount_paise BIGINT NOT NULL CHECK (amount_paise > 0),
    category TEXT NOT NULL,
    label TEXT NOT NULL,
    time_bucket TEXT NOT NULL CHECK (time_bucket IN ('MORNING', 'AFTERNOON', 'EVENING', 'LATE_NIGHT')),
    source TEXT NOT NULL CHECK (source IN ('NOTIFICATION', 'WIDGET_PRESET', 'QUICK_ADD')),
    transaction_status TEXT NOT NULL DEFAULT 'NORMAL' CHECK (transaction_status IN ('NORMAL', 'REFUND', 'REVERSED')),
    spent_at BIGINT NOT NULL,
    client_updated_at BIGINT NOT NULL,
    server_updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (user_id, client_tx_id)
);

ALTER TABLE public.transactions ENABLE ROW LEVEL SECURITY;

-- Clients may only SELECT their own rows; all writes/deletes go through secured RPCs.
DROP POLICY IF EXISTS "tx_select_own" ON public.transactions;
DROP POLICY IF EXISTS "tx_insert_own" ON public.transactions;
DROP POLICY IF EXISTS "tx_update_own" ON public.transactions;
DROP POLICY IF EXISTS "tx_delete_own" ON public.transactions;

CREATE POLICY "tx_select_own" ON public.transactions
    FOR SELECT USING (auth.uid() = user_id);

-- 3. Append-only Research Consent Audit Log
CREATE TABLE IF NOT EXISTS public.consent_audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    consent_granted BOOLEAN NOT NULL,
    policy_version TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE public.consent_audit_log ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "consent_select_own" ON public.consent_audit_log;
DROP POLICY IF EXISTS "consent_insert_own" ON public.consent_audit_log;

CREATE POLICY "consent_select_own" ON public.consent_audit_log
    FOR SELECT USING (auth.uid() = user_id);

CREATE POLICY "consent_insert_own" ON public.consent_audit_log
    FOR INSERT WITH CHECK (auth.uid() = user_id);

-- 4. Timestamp-guarded Idempotent Upsert RPC (derives user_id strictly from auth.uid())
CREATE OR REPLACE FUNCTION public.upsert_transactions(p_rows JSONB)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_uid UUID := auth.uid();
    v_row JSONB;
    v_acked TEXT[] := ARRAY[]::TEXT[];
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required';
    END IF;

    INSERT INTO public.users (id, tier)
    VALUES (v_uid, 'FREE')
    ON CONFLICT (id) DO NOTHING;

    FOR v_row IN SELECT * FROM pg_catalog.jsonb_array_elements(p_rows)
    LOOP
        INSERT INTO public.transactions (
            user_id,
            client_tx_id,
            amount_paise,
            category,
            label,
            time_bucket,
            source,
            transaction_status,
            spent_at,
            client_updated_at,
            deleted
        )
        VALUES (
            v_uid,
            v_row->>'client_tx_id',
            (v_row->>'amount_paise')::BIGINT,
            v_row->>'category',
            v_row->>'label',
            v_row->>'time_bucket',
            v_row->>'source',
            COALESCE(v_row->>'transaction_status', 'NORMAL'),
            (v_row->>'spent_at')::BIGINT,
            (v_row->>'client_updated_at')::BIGINT,
            COALESCE((v_row->>'deleted')::BOOLEAN, FALSE)
        )
        ON CONFLICT (user_id, client_tx_id) DO UPDATE
        SET
            amount_paise = EXCLUDED.amount_paise,
            category = EXCLUDED.category,
            label = EXCLUDED.label,
            time_bucket = EXCLUDED.time_bucket,
            source = EXCLUDED.source,
            transaction_status = EXCLUDED.transaction_status,
            spent_at = EXCLUDED.spent_at,
            client_updated_at = EXCLUDED.client_updated_at,
            server_updated_at = pg_catalog.now(),
            deleted = EXCLUDED.deleted
        WHERE EXCLUDED.client_updated_at > public.transactions.client_updated_at;

        v_acked := pg_catalog.array_append(v_acked, v_row->>'client_tx_id');
    END LOOP;

    RETURN pg_catalog.jsonb_build_object('acked_ids', pg_catalog.to_jsonb(v_acked));
END;
$$;

REVOKE ALL ON FUNCTION public.upsert_transactions(JSONB) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.upsert_transactions(JSONB) TO authenticated;

-- 5. Account deletion is intentionally deferred until verified via a Supabase Edge Function
-- (using supabase.auth.admin.deleteUser) and end-to-end app flow testing.
