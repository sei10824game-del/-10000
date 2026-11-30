# Tracking optimization decision

- Guarded duplicate-move omission (46283157802): average sampled MSPT down 14.01% at 300 and 19.53% at 400, three paired 2400-tick runs each.
- Shadow audit (46321945061) observed 55,042 / 65,706 start/stop events and synthetic packets during calls proposed for omission at 300 / 400 respectively. Reject that optimization; no production port.
- New experiment: only for exact ClonePlayer instances with no direct passengers, compare existing getEffectiveRange return against scaledRange(range) in a temporary audit. Only after the audit passes, benchmark a temporary early return using live scaledRange; keep all tracking calls and recipient logic, and retain original handling for mounted clones and other entity classes. Mixed-MOD Mixin compatibility not established. No production changes or release JAR.

## Range fast-path decision (46329685245)
- 300: 95.4723 -> 102.3457 sampled MSPT (+7.199%); 400: 126.5573 -> 128.5327 (+1.561%). Three complete pairs each; one recovered pair and two fresh pairs per population. Reject the instrumented candidate, no production port. The audit observed no range mismatches, but timing includes probe overhead and does not establish full compatibility.
- Full suite 46329685178: 14 required tests failed on unchanged experimental branch. Start isolated reproduction on pinned event baseline and integrated source; no gameplay changes. Tests remain unmodified and failure remains a failure.

- Isolated run 46336635914: mining and corner combat passed on both pinned revisions. Food aid passed baseline, failed integrated; child food failed baseline, passed integrated (single trial each). CivicWork.cancel clears food receipt state on FEED exit; possible missed credit after delivery, not proven. Trace both versions three times, retaining original assertions and outcome. No gameplay changes.
