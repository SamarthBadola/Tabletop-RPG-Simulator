# Step 16 live view verification

## Live benchmark

The PostgreSQL acceptance test ran 25 measured clock advances after warming two commands per connection. The DM issued each command and a separate signed-in player received the resulting invalidation through the server-sent event stream. The test also checked the next frame and the campaign's connection count after membership revocation.

| Measurement | Observed |
| --- | ---: |
| Command p95 without a pathfinder call | 140.39 ms |
| Command start to event delivery p95 | 140.89 ms |
| Active streams before connect, at peak and after revocation | 0 / 1 / 0 in each of five cycles |

The command met the 150 ms target for actions without a pathfinder call. The benchmark does not measure pathfinder latency. The 65 shared pathfinder cases ran separately against the local versioned C++ image.

## Acceptance evidence

| Coverage | Verification |
| --- | --- |
| T-132, T-155, T-169 | Separate authenticated streams received their own audience signals, reopened with state first, omitted player versions, enforced the per-user cap and stopped delivering after revocation. |
| Player T-133 | Only the owning player received and could answer the scene reaction. The reply could be replayed without reopening the window. |
| T-151 | The decision panel kept the original action ID and a one-time default left the campaign setting undecided. |
| T-182, T-184, T-190 | Quiet combat transitions refreshed the table, scene previews stayed private, the survivor kept its hit points, a two-round effect became 12 seconds and retrying confirmed travel spent time once. |
| T-183, T-188, T-189 | Rest tests exercised zero and missing plans, invitations and cancellation, parties of 1 to 30, recorded rolls, a new application context against the same PostgreSQL database, rollback of a failed final write, competing roll and stop decisions, and retries without extra spending. |
| Step 16 T-191 | Player and DM routes refused uninvited access, foreign answers, stale reviews and conflicting commands. Owner-only reports and hidden monster state stayed outside other players' responses. |
| Step 16 T-195 | The client test delivered a stale response after the newer one. A local headless Edge smoke checked native SSE delivery, reconnect, focus, a phone viewport, both themes and reduced motion against the basic table stub, with zero automatic action posts. |
| Step 16 T-196 | PIT killed 190 of 229 rest-resolver mutations (83%) and all 10 monster-health mutations. The rest tests detect replayed dice, a repeated Song of Rest roll and healing past the HP cap. The live integration tests exercise the ownership, activation, audience, clock and duplicate-commit guards. |

The acceptance suite is `LiveStreamsIT`. The deterministic rest cases are in `RestResolverTest` and the stale-response test runs with `node --test app/src/test/js/live-table.test.cjs` from the repository root.
