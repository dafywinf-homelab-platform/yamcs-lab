# Release and delivery

The same pipeline as ddd-microservices-lab
([its guide](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/release-and-delivery.md) explains each
part in detail). This page covers what is specific to yamcs-lab.

```
PR (Conventional Commit title) ──squash──▶ main
  └─ CI: build + tests ─▶ semantic-release tags <component>-vX.Y.Z ─▶ image to GHCR ─▶ tick Renovate in yamcs-lab-deploy
       yamcs-lab-deploy: Renovate PR (version@digest) ─▶ Validate passes ─▶ auto-merge ─▶ Argo CD syncs SIT
```

## Components and versions

| Component | Folder | Tag | Image |
|---|---|---|---|
| Yamcs | `yamcs-server/` | `yamcs-server-vX.Y.Z` | `ghcr.io/dafywinf-homelab-platform/yamcs-server` |
| Simulator | `simulator/` | `simulator-vX.Y.Z` | `ghcr.io/dafywinf-homelab-platform/yamcs-simulator` |

The PR title decides the version: `fix:` patch, `feat:` minor, `feat!:` major; `chore:`, `docs:`, `ci:`, `test:`,
`refactor:` release nothing. Only commits that touch a component's folder count towards its release.

## Keeping Yamcs current

`yamcs-server/pom.xml` pins Yamcs in one property, `yamcsVersion`, used by `yamcs-core` and `yamcs-web`. Renovate
updates it from Maven Central:

* The PR is titled **`fix(deps): …`**, not the usual `chore(deps)`, so merging it releases yamcs-server and the new
  Yamcs reaches SIT. With `chore:` it would merge and never deploy.
* **Patch** releases of Yamcs merge themselves once CI passes, smoke test included. **Minor** releases wait for
  review: read the [Yamcs release notes](https://github.com/yamcs/yamcs/releases) first, as configuration changes
  between minors. **Major** releases wait in the Dependency Dashboard.

## Quality checks

| Check | Runs on | Blocks |
|---|---|---|
| PR title is a Conventional Commit | every PR | the merge |
| yamcs-server: unit tests, then the smoke test against the release image | PRs and pushes touching `yamcs-server/` or `simulator/` | the merge, and the release |
| simulator: ruff (lint and format), pytest | PRs and pushes touching `simulator/` | the merge, and the release |
| Test summary on the run page, Allure report (artifact; GitHub Pages on main), PR comment | as above | – |

## The command host

Yamcs resolves the command host (`YAMCS_TC_HOST`) once, when link `udp-out` starts. If the name does not resolve at
that moment, the link **drops every command while still reporting status OK** (found by the smoke test, Yamcs
5.13.7). So the simulator must be resolvable before Yamcs starts: the smoke test starts it first, and in Kubernetes
the simulator's Service is created in an earlier sync wave than Yamcs. Restarting Yamcs recovers.
