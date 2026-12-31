# Independent review task

Read AGENTS.md, active phase, docs/PROGRESS.md, docs/REQUIREMENTS.md, governing decisions, protocol, security and test plan. Review the implementer's committed diff against the authorized phase; do not modify files unless explicitly requested. Confirm current branch/commit and avoid agent write conflicts.

Report findings in impact order with files/lines, requirement/test IDs, reproduction, observed vs inferred, and suggested minimal fixes. Review offline-only operation, direct-first behavior, lifecycle/permissions, relay/queue/duplicate/hop/time limits, ACK semantics, privacy, key/crypto handling where in scope, test fidelity and scope creep. Run safe local checks when available, clearly mark physical tests not run unless actually executed. Do not claim gate approval on owner's behalf. Provide an evidence-based recommendation: ready for owner review, needs fixes, or blocked.
