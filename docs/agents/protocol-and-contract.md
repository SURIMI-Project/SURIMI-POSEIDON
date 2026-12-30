# Protocol and contract

- Generated protocol classes come from the buf registry: the
  `build.buf.gen:surimi_surimi-protocol_grpc_java` dependency in
  `build.gradle.kts`, whose version ends with the protocol commit hash. Bumping
  the protocol means changing that version. The `.proto` sources live in the
  separate SURIMI-protocol repo (`../SURIMI-protocol` in the usual workspace
  layout).
- Each gRPC method has exactly one `RequestHandler` subclass, registered in
  `FisheryService`. Handlers that need a live simulation extend
  `WithSimulationRequestHandler` and receive its
  `SimulationManager.SimulationProperties`.
- `InitialiseSimulation` delivers the **contract**: the species, markets,
  currencies, price categories, fleet segments, and units the models in the
  ensemble may exchange information about. Listing an item permits that
  exchange, so expect information about any contract item, including one the
  scenario lacks. The contract neither requires POSEIDON to model an item nor
  bars it from modelling more. `SimulationProperties` holds what POSEIDON keeps
  of it. Invariants every handler upholds:
  - Outputs only mention contract items; anything else POSEIDON models is
    skipped.
  - Fleet segments: only those with `model` equal to `Server.MODEL_NAME` count;
    there must be at least one and no two may overlap. Blank segment fields are
    wildcards (`FleetSegment.covers` / `overlaps`). Each vessel is reported
    under the contract segment covering it
    (`SimulationProperties.findContractFleetSegment`, with the vessel's segment
    from the scenario's `FleetSegmentMapper` component); uncovered vessels are
    skipped.
  - Currencies: every scenario market the contract lists trades in one of the
    contract's currencies, or `InitialiseSimulation` fails with
    `FAILED_PRECONDITION`. Markets outside the contract go unchecked.
    `MarketLookup` lists the scenario's markets.
  - Masses cross the wire in the contract's mass unit. Convert with
    `SimulationProperties.convertKgToContractMassUnit` /
    `convertContractMassUnitToKg`; parse unit strings with POSEIDON's
    `Measurements`, which registers the si-units labels (`t`, `kn`, …) first.
- Of the updates, only `UpdateBiomass` checks species against the contract,
  comparing code and life stage exactly; the handler's Javadoc lists all it
  refuses. Prices and quotas need a looser rule: the market prices plain hake
  under a contract that lists only its life stages.
- `Simulation.getComponent(Class)` only finds top-level scenario components (and
  members of collections among them), not objects nested inside other
  components. To reach something from a handler, register it as its own
  component, and reference that same factory object inside any other component
  that needs it: products are shared by factory identity
  (`POSEIDON/docs/how-it-works/runtime-model.md`, "Component ownership").
- A vessel's attributes are the columns of its register row
  (`fleet_register.csv` for NW Med), and every action, catch and sale keeps the
  attributes the vessel had when it happened. Code that reports or judges
  something after the fact (the handlers, the TAC quotas, the closures, the
  landings accumulator) reads those recorded attributes, through the attribute
  readers (`stringAttribute("main_fishing_gear")`), not the vessel as it is now.
