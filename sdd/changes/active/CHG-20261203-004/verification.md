# Verification
NOT_RUN. Proposal only.

First implementation slice: scope duplicate acknowledgement to inbox insert; add mocked unit tests. CI pending. Outbound projection and ordering remain unimplemented; no acceptance claim.

Second implementation slice: versioned outbound consumer and asset revision column. Legacy outbound remains inbox-only. Producer and inbound/transfer revision support are pending; not deployable as a complete feature. CI pending.

Third slice: producer revision allocation in existing outbox transaction; versioned inbound/transfer projection; legacy arrival restricted to revision zero. CI and real DB tests pending. Rollout requires drain and reconcile before enabling versioned producer; legacy messages must not be replayed across cutover. No production acceptance.

Fourth slice: added five mocked asset projection tests for outbound, stale revisions, gaps/equal revisions, source mismatch, and versioned arrival. Prior commit CI passed; new tests pending. Real transaction and producer tests still pending.

Fifth slice: warehouse outbox mock tests and explicit Surefire version. Prior CI green, actual test counts not inspected. New CI and real database evidence pending.
