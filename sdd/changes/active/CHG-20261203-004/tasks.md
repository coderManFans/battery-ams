# Tasks
- [x] Clarify lifecycle and location semantics (user approved)
- [x] Implement consumer projection and warehouse tests
- [x] Scope duplicate-key acknowledgement to inbox insertion
- [x] Define per-battery movement revision for greenfield contract
- [x] Verify normal CI and real Compose integration at 8fbc5c2
- [ ] Complete rule-to-test mapping and review uncovered cases
- [ ] Review and converge

Historical migration and replay excluded by user decision. Redis lock expiry itself is not independently proven by concurrent MySQL duplicate test.
