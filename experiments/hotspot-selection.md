# Hotspot selection recheck
No release adoption. Baseline 1f351f21eab2fd30defc9c3319b88f2105008bd0.
Farm index ca0634308d5e8b079e197223c734b882a19e335f: paired median mean sampled MSPT +1.902% (100), -5.222% (300), heap -7.053% and -4.371%. Build compiled; six of 467 required GameTests failed, no new farm-index test among failures.
Combat broadphase 5b5a3af4cfc64e41afa7eb18adbd483aeed07ff1: original candidate 05ed53098b69a9914e36879ebaabb5040cf88270 had mean MSPT -3.989% (100), -3.509% (300), heap +6.379% and -5.336%. Original standalone geometry test failed with class initialization error; pure helper extracted for retest. Not verified after correction.
Combined experiment tests interaction. Five pairs per population, not deterministic replay. Do not add individual improvement percentages. Same revision controls previously varied up to 7.474% (100) and 6.436% (300); even performance candidate is not proof of a speedup or equivalent gameplay.
Other candidates are held or pending. No production merge. Exact Brain replay was corrected separately to bypass server scheduler in JUnit; it cannot validate world behavior.
