# Deployment scope — greenfield demo

User decision: Battery AMS is a new project. Historical data migration, legacy message replay, existing production reconciliation and migration rehearsals are out of scope for this change and are not acceptance gates.

Use a fresh demo database with Flyway migrations and the current producer/consumer contract. Preserve Redis and transactional inbox idempotency, movement revision checks, transaction rollback and normal cross-service acceptance. Existing compatibility branches need not be expanded for historical business.

Production migration or upgrade planning is deferred until an actual deployed baseline and business need exist. This does not waive normal functional tests.
