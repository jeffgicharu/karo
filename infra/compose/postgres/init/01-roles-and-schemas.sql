-- Mirrors production: one database, one schema per service, one login role per service that owns
-- its schema and has no rights anywhere else. The passwords are for local development only.
REVOKE ALL ON SCHEMA public FROM PUBLIC;
REVOKE ALL ON DATABASE karo FROM PUBLIC;

DO $$
DECLARE
    service text;
BEGIN
    FOREACH service IN ARRAY ARRAY['gateway', 'intake', 'ledger', 'notify'] LOOP
        EXECUTE format('CREATE ROLE karo_%1$s LOGIN PASSWORD %2$L', service, 'karo_' || service);
        EXECUTE format('GRANT CONNECT ON DATABASE karo TO karo_%s', service);
        EXECUTE format('CREATE SCHEMA karo_%1$s AUTHORIZATION karo_%1$s', service);
    END LOOP;
END
$$;
