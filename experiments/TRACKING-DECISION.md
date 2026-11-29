# Tracking optimization decision

- Guarded duplicate-move omission (46283157802): average sampled MSPT down 14.01% at 300 and 19.53% at 400, three paired 2400-tick runs each.
- Shadow audit (46321945061) observed 55,042 / 65,706 start/stop events and synthetic packets during calls proposed for omission at 300 / 400 respectively. Reject that optimization; no production port.
- New experiment: only for exact ClonePlayer instances with no direct passengers, compare existing getEffectiveRange return against scaledRange(range) in a temporary audit. Only after the audit passes, benchmark a temporary early return using live scaledRange; keep all tracking calls and recipient logic, and retain original handling for mounted clones and other entity classes. Mixed-MOD Mixin compatibility not established. No production changes or release JAR.
