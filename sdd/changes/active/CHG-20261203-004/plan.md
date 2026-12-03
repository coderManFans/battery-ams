# Technical plan (draft)
- Existing nullable current_location_type/current_location_id permit clearing without schema change.
- Preserve lifecycle, health, ownership; update version on actual location change.
- Match tenant, battery code and source warehouse; do not clear another warehouse or station.
- Inbox and projection remain atomic. Same event ID replay remains deduplicated.
- Same-warehouse re-inbound followed by delayed old outbound cannot be distinguished by source match alone. Investigate producer sequence/version before implementation; timestamps alone are not a guaranteed ordering mechanism.
- Movement audit: evaluate dedicated history versus existing inbox payload; do not write false lifecycle transitions.
- Direct and reserved dispatch share contract. No rental activation in scope.
