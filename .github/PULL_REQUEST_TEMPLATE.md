## Summary
<!-- Describe what this PR changes and why -->

## Checklist
- [ ] Ran `./gradlew :app:testDebugUnitTest :app:lintDebug` locally (all green)
- [ ] Core modified files remain modular (`<= 800` lines target)
- [ ] Verified binary provenance (`bash scripts/verify-binaries.sh`) if native libs changed
- [ ] Zero `alpha`/`beta` dependencies or hardcoded secrets added
- [ ] Updated [CHANGELOG.md](CHANGELOG.md) / docs if user-facing behavior changed
