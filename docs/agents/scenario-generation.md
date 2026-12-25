# Scenario generation

`scenarios/northwestern_med.yaml` is **generated**:
`./gradlew writeNorthwesternMedScenario` runs
`uk.ac.ox.poseidon.io.ScenarioWriter` on `NorthwesternMedScenario`, and
`stageForImage` runs it too, so the Docker image always embeds a fresh copy. It
lives in this repo, not in the `inputs` submodule, because it changes with the
Java code. The data files in `inputs/northwestern_med/` are produced upstream by
the SURIMI-data_preprocessing pipelines, not by this repo.

The YAML is not meant to be edited by hand, by anyone: the framework does not
guard against the mistakes a hand edit can introduce (a cycle of anchors, say).
`./gradlew run` still reads it as is. For agents, the rule is strict:

To change the scenario, edit `NorthwesternMedScenario.java` (or the factories it
composes) and regenerate, committing the YAML with the Java change. The
committed YAML must come from actually running the writer task — a hand edit or
scripted find-and-replace by an agent is never acceptable, however safe it looks
or however well it matches a regenerated copy. Commit whatever the writer task
produces: the YAML needs no review, and any drift from earlier changes goes into
the same commit.

`scenarios/anchovy_bay.yaml` follows the same rules, with
`AnchovyBayScenario.java` and `./gradlew writeAnchovyBayScenario`.
`stageForImage` regenerates both served scenarios using the inputs at the
recorded submodule commit.

A pointer bump that changes `anchovy_bay/catchabilities.csv` must regenerate
`scenarios/anchovy_bay.yaml` in the same commit. The writer embeds those
catchabilities. The deployed service downloads the other inputs at startup from
S3, which mirrors the inputs repo's `master` on every push. A container started
after a pipeline revision reaches S3 can use the new register, fleet
characteristics and habitats with the previous image's catchabilities. It gives
no warning because `S3Inputs` compares the bucket with its own startup download.
A vessel of a new gear fails when it resolves its components until the gear is
added to `gearCodes` in `AnchovyBayScenario`.

Bump the pointer immediately after pushing revised inputs so CI can build the
replacement image. The input push triggers S3 sync, and the pointer bump
triggers the image build. The mismatch remains possible until the rebuilt image
is deployed.

## Scenario packages

Under `src/main/java/eu/project/surimi/poseidon/scenarios/`: `minimal/` holds
the test scenario, `northwesternmed/` the Northwestern Mediterranean scenario
(with its UI and calibration entry point), and `anchovybay/` the Anchovy Bay
scenario (with a UI, calibration entry points, and a local version that plays
biomass and prices from its input files).
