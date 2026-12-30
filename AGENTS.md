# AGENTS.md

Longer topic-specific docs live in `docs/agents/` — read the relevant one before
working in the area it covers:

- `docs/agents/scenario-generation.md` — before changing or regenerating a
  scenario YAML, or reviewing a regenerated one.
- `docs/agents/protocol-and-contract.md` — before touching a gRPC handler, the
  contract, or the protocol version.
- `docs/agents/ewe-models.md` — before touching the `ewe` package or the Anchovy
  Bay scenario.
- `docs/agents/testing.md` — before writing or running service tests.
- `docs/agents/docker-image.md` — before building or pushing the image.

## What this is

SURIMI-POSEIDON is a gRPC service (Java 25) that wraps the **POSEIDON**
agent-based fisheries model and exposes it to the SURIMI controller as the
`FisheryService` gRPC API. This repo is the _service layer_: gRPC handlers,
request/response mapping, TAC-quota tracking, and the concrete scenarios that
get served (Northwestern Mediterranean and Anchovy Bay in production, and a
minimal scenario for tests). The simulation framework itself (agents, biology,
regulations engine, YAML scenario (de)serialization, GUI) lives in the
`POSEIDON/` submodule.

Read before working here:

- `POSEIDON/AGENTS.md` and the `POSEIDON/docs/how-it-works/` and
  `POSEIDON/docs/coding-rules/` docs it lists — before touching code under
  `POSEIDON/`, and for the Factory/Scenario pattern this repo's scenarios and
  factories also follow. `POSEIDON/docs/coding-rules/conceptual-correctness.md`
  applies here too.
- `POSEIDON_architecture.md` — gRPC method tables, interceptor stack, error
  handling, k8s/env config, CI. It is hand-maintained and lags the code; where
  they disagree, the code wins.

## Composite build

The root project (`src/main`, `src/test`, package `eu.project.surimi.poseidon`)
is a single Gradle project that `includeBuild("POSEIDON")`s the submodule,
substituting `POSEIDON:<module>` coordinates for its subprojects (see
`settings.gradle.kts`). Consequences:

- Root tests run **without a module prefix**: `./gradlew test`.
- Submodule tests need the included-build prefix from the root:
  `./gradlew :POSEIDON:core:test`. The `./gradlew :core:test` form in
  `POSEIDON/AGENTS.md` only works from inside `POSEIDON/`.
- `./gradlew :POSEIDON:build` from the root runs the submodule's tests but not
  its SpotBugs, Checkstyle or Spotless checks. For the full check, run
  `./gradlew build` from inside `POSEIDON/`; a module's
  `./gradlew :POSEIDON:<module>:build` from the root runs its SpotBugs and
  Checkstyle but not Spotless.

## Commands

Root tests take about 3 minutes, mostly NW Med runs.

```
./gradlew writeNorthwesternMedScenario       # regenerate scenarios/northwestern_med.yaml (writeAnchovyBayScenario likewise)
./gradlew run --args="-p 50051"              # run the server locally
./gradlew runNorthwesternMedGui              # NW Med GUI on local inputs (runAnchovyBayGui likewise)
./gradlew runNorthwesternMedCalibration --args="--population 40"  # calibrate NW Med; size the population to the machine
./gradlew runAnchovyBayCalibrationPilot --args="--seeds 10 --monthly-landings pilot.csv"  # measure what the next command's settings are chosen from
./gradlew runAnchovyBayCalibration --args="--population 40 --generations 50 --seeds 3"
```

## Code style

Follow `POSEIDON/docs/coding-rules/code-style.md`; its scenario-class
conventions apply to `NorthwesternMedScenario` and `AnchovyBayScenario`. Run
`./gradlew spotlessApply` after editing Java or Markdown. On a fresh clone, run
`./gradlew spotlessInstallGitPrePushHook` once: it adds a Spotless check to the
pre-push hook, after the Git LFS lines, so a formatting slip stops the push
instead of the CI build that publishes the image. The `POSEIDON/` submodule
needs its own hook; `POSEIDON/docs/coding-rules/code-style.md` says how to write
it for a submodule checkout. Checkstyle reads the submodule's
`POSEIDON/config/checkstyle/checkstyle.xml`; the formatting setup and the
`checkstyle` version are duplicated in `POSEIDON/`, so change both repos
together.

## Submodules

Two submodules (`.gitmodules`), each its own repo:

- `POSEIDON/` — framework code, `main` branch of `poseidon-fisheries/POSEIDON`.
- `inputs/` — scenario data (`SURIMI-Project/SURIMI-POSEIDON_inputs`, `master`
  branch); large files are in Git LFS.

After cloning or pulling: `git submodule update --init --recursive`.

- `M POSEIDON` / `M inputs` in `git status` means the submodule's checked-out
  commit differs from the recorded pointer, not uncommitted work here. Stage
  files by path so an unrelated pointer bump doesn't ride along.
- A change that touches a submodule is two commits: one inside the submodule,
  then a pointer bump here. Push the submodule commit before pushing a
  superproject commit that points to it.

## Merging and licensing

Merging (fast-forward only) and license headers follow `POSEIDON/AGENTS.md`.
