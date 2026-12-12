# Engineering standards (G01–G07)
Status: proposed under engineering quality change; not yet accepted.

## Mandatory rules
- E-JAVA-01: PascalCase classes, camelCase methods/variables, UPPER_SNAKE_CASE constants; meaningful domain names; public business APIs and non-obvious invariants have useful JavaDoc. No blanket comment generation.
- E-ARCH-01: Controller validates and maps DTOs; application service orchestrates and owns transactions; domain encapsulates rules; repository/mapper owns persistence; client owns remote transport; job/listener delegates to service. Dependencies point inward. No direct cross-service database access.
- E-SQL-01: business SQL in MyBatis XML only, explicit columns, parameter binding with #{}, typed results, tenant predicates, preserve locking and affected-row checks. Dynamic identifiers require allowlists; no raw user interpolation. Flyway remains responsible for DDL.
- E-DATA-01: typed entities, DTOs, enums and money BigDecimal; preserve API names, status values, precision and null semantics. No Map as core business model.
- E-API-01: preserve existing HTTP contracts; centralized exception mapping with stable error codes; do not expose internal exception messages or secrets. Validate input and authorization.
- E-TX-01: document transaction boundaries, idempotency, row locks, retry and compensation. Do not move remote side effects across transaction boundaries without explicit behavior verification.
- E-LOG-01: SLF4J structured contextual logs; do not log tokens, credentials or personal data. Preserve correlation identifiers.
- E-FE-01: Vue views delegate transport to typed API modules; separate layouts, components, composables, router and types as needed. No untyped core models or direct view fetch. Preserve business workflows and accessibility. Lock dependencies; npm ci.
- E-TEST-01: maintain existing MySQL and Compose evidence; test concurrency, tenant isolation, money and failure paths. Core line >=80%, branch >=70% target measured on real code; no excluded business logic or weakened assertions.
- E-GATE-01: format, static analysis, architecture, tests and SDD evidence gate changes. Transitional baseline must be exact, non-increasing, reviewed and removed by G07. Do not claim unexecuted checks passed.

## Review checklist
Review layer dependencies, API compatibility, SQL tenant/locking semantics, transaction and event idempotency, meaningful naming/comments, secrets, frontend types, regression and CI SHA before approval. No merge without required review and successful applicable checks.
