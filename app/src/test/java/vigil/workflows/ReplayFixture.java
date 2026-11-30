package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.engine.TestHandlers;
import vigil.engine.api.EngineService;
import vigil.engine.api.RunMode;
import vigil.engine.api.RunState;
import vigil.engine.api.RunView;
import vigil.incidents.api.AffectedServiceCopy;
import vigil.incidents.api.AlertCopy;
import vigil.incidents.api.DataCategory;
import vigil.incidents.api.EvidenceKind;
import vigil.incidents.api.FinalReason;
import vigil.incidents.api.GroupingReason;
import vigil.incidents.api.HypothesisCopy;
import vigil.incidents.api.IdentityPairCopy;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.MembershipView;
import vigil.incidents.api.NotifiedPurpose;
import vigil.intake.IntakeFixture;
import vigil.knowledge.api.KnowledgeService;
import vigil.knowledge.api.PastIncidentView;
import vigil.knowledge.api.SearchOutcome;
import vigil.knowledge.api.SearchRequest;
import vigil.knowledge.api.SearchResult;
import vigil.routing.api.RoutingRule;
import vigil.routing.api.RoutingService;
import vigil.routing.api.RuleSetView;
import vigil.servicemap.api.ComponentView;
import vigil.servicemap.api.ServiceMapService;
import vigil.servicemap.api.ServiceView;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.Key;
import vigil.shared.StepCall.StepType;
import vigil.shared.TenantId;
import vigil.testsupport.MutableClock;
import vigil.workflows.api.TestReplayState;
import vigil.workflows.api.TestReplaySubject;
import vigil.workflows.api.TestReplayView;
import vigil.workflows.api.WorkflowService;

/**
 * The fixture of P-36's test replay tests: a demo-bundle tenant (DD-F-01 to DD-F-07) on the test
 * clock with {@link TestHandlers}, and helpers that make the storm incident with its first live run
 * on version 1 (acknowledged 200 s after {@code s-wait-ack} started, with a similarity match with
 * PI-1001, whose fix is {@code purge-archived-txlogs}), incidents that cannot be replayed, the
 * routing change of SL-O-21, drafts and replays.
 */
public final class ReplayFixture implements AutoCloseable {

  public static final MutableClock CLOCK = new MutableClock(Instant.parse("2026-11-30T08:00:00Z"));
  public static final long ACKNOWLEDGED_AFTER_S = 200;
  private static final Actor CORRELATION = Actor.module("vigil-correlation");
  private static final Actor RECOVERY = Actor.module("vigil-recovery");
  private static final Duration WAIT = Duration.ofSeconds(30);

  /** The test clock. */
  public static class Beans {

    @Bean
    @Primary
    Clock replayClock() {
      return CLOCK;
    }
  }

  public final DemoWorkflowFixture demo;
  public final TenantId tenant;
  public final TestHandlers handlers;
  public final WorkflowService workflows;
  public final EngineService engine;
  public final IncidentService incidents;
  public final RoutingService routing;
  public final TransactionTemplate tx;
  public final UUID admin;
  private final ServiceMapService serviceMap;
  private final KnowledgeService knowledge;
  private long revision;

  public ReplayFixture(String host) {
    demo = new DemoWorkflowFixture(host, Beans.class, TestHandlers.Beans.class);
    tenant = demo.tenant();
    handlers = demo.app.context().getBean(TestHandlers.class);
    workflows = demo.workflows;
    engine = demo.app.context().getBean(EngineService.class);
    incidents = demo.app.context().getBean(IncidentService.class);
    routing = demo.app.context().getBean(RoutingService.class);
    serviceMap = demo.app.context().getBean(ServiceMapService.class);
    knowledge = demo.app.context().getBean(KnowledgeService.class);
    tx = new TransactionTemplate(demo.app.context().getBean(PlatformTransactionManager.class));
    admin = demo.userId(tenant, "admin");
    UUID nocL1 = demo.userId(tenant, "noc-l1");
    handlers.answer(
        StepType.NOTIFICATION,
        call -> {
          incidents.recordNotifiedTeam(
              tenant,
              Actor.module("vigil-notifications"),
              call.incidentId(),
              new Key("noc-l1"),
              NotifiedPurpose.INCIDENT_NOTIFICATION);
          return TestHandlers.completed("sent");
        });
    handlers.answer(
        StepType.ESCALATION,
        call -> {
          if (call.stepId().value().equals("s-wait-ack")) {
            CLOCK.advance(Duration.ofSeconds(ACKNOWLEDGED_AFTER_S));
            incidents.acknowledge(tenant, call.incidentId(), nocL1);
          }
          return TestHandlers.completed("next");
        });
  }

  /**
   * The storm incident (hypothesis {@code srv-db-01}, P1, owner {@code db-ops}) with its first live
   * run on version 1 finished through the storm path, and a similarity match with PI-1001.
   */
  public UUID stormIncident() {
    UUID incident = forming(List.of("srv-db-01", "db-subscriber"), "srv-db-01");
    awaitLiveRun(incident);
    open(incident);
    UUID run = awaitLiveRun(incident);
    await(() -> engine.run(tenant, run).orElseThrow().state() == RunState.FINISHED);
    PastIncidentView past = knowledge.pastIncident(tenant, "PI-1001").orElseThrow();
    SearchResult result =
        knowledge.search(
            new SearchRequest(
                tenant,
                incident,
                null,
                past.alertTypes(),
                past.affectedServiceKeys(),
                past.hypothesisComponentKey()));
    assertThat(((SearchResult.Searched) result).result().outcome()).isEqualTo(SearchOutcome.MATCH);
    return incident;
  }

  /** A {@code forming} incident (with its live run waiting). */
  public UUID formingIncident() {
    UUID incident = forming(List.of("srv-db-01"), "srv-db-01");
    awaitLiveRun(incident);
    return incident;
  }

  /** A {@code merged} incident. */
  public UUID mergedIncident() {
    UUID survivor = forming(List.of("srv-db-01"), "srv-db-01");
    UUID absorbed = forming(List.of("srv-db-01"), "srv-db-01");
    awaitLiveRun(survivor);
    awaitLiveRun(absorbed);
    tx.executeWithoutResult(
        status -> incidents.merge(tenant, CORRELATION, survivor, List.of(absorbed)));
    return absorbed;
  }

  /**
   * A {@code resolved} incident with no live run: created, opened and resolved in one transaction,
   * so vigil-workflows finds it no longer startable.
   */
  public UUID incidentWithoutRun() {
    return tx.execute(
        status -> {
          UUID incident = create(List.of("srv-db-01"), "srv-db-01");
          openNow(incident);
          UUID verification = Ids.newId();
          incidents.addEvidence(
              tenant,
              RECOVERY,
              incident,
              EvidenceKind.RECOVERY_VERIFICATION,
              verification,
              "Monitoring: Zabbix lab",
              CLOCK.instant(),
              "Recovered.",
              "{\"outcome\": \"recovered\"}",
              DataCategory.INCIDENT_RECORD);
          incidents.resolve(tenant, RECOVERY, incident, verification);
          return incident;
        });
  }

  private UUID forming(List<String> components, String hypothesis) {
    return tx.execute(status -> create(components, hypothesis));
  }

  private UUID create(List<String> components, String hypothesis) {
    UUID incident =
        incidents.create(
            tenant,
            CORRELATION,
            Ids.newId(),
            alert(components.getFirst()),
            new GroupingReason("created_incident", null, null, null, null));
    for (String component : components.subList(1, components.size())) {
      incidents.addAlert(
          tenant,
          CORRELATION,
          incident,
          Ids.newId(),
          alert(component),
          new GroupingReason("joined", Ids.newId(), "same_component", List.of("c"), 10L));
    }
    ComponentView view = serviceMap.component(tenant, hypothesis).orElseThrow();
    List<AffectedServiceCopy> services =
        serviceMap.affectedServices(tenant, components).stream()
            .map(
                service -> {
                  ServiceView s = serviceMap.service(tenant, service.serviceKey()).orElseThrow();
                  return new AffectedServiceCopy(
                      service.serviceKey(),
                      service.name(),
                      s.criticality() == null ? null : s.criticality().key(),
                      service.viaComponentKeys());
                })
            .toList();
    incidents.setHypothesisAndImpact(
        tenant,
        CORRELATION,
        incident,
        new HypothesisCopy(
            1,
            hypothesis,
            view.name(),
            view.kind().key(),
            view.criticality() == null ? null : view.criticality().key()),
        Ids.newId(),
        services);
    return incident;
  }

  private static AlertCopy alert(String component) {
    return new AlertCopy(
        Ids.newId(),
        "zabbix",
        "k-" + UUID.randomUUID(),
        "disk_full",
        "Disk full",
        "Disk /data full on " + component,
        component,
        new IdentityPairCopy("component", component),
        CLOCK.instant());
  }

  private void open(UUID incident) {
    tx.executeWithoutResult(status -> openNow(incident));
  }

  private void openNow(UUID incident) {
    Map<UUID, FinalReason> reasons = new LinkedHashMap<>();
    for (MembershipView member : incidents.members(tenant, incident)) {
      reasons.put(member.alertId(), new FinalReason(null, FinalReason.ONLY_ALERT, null, null));
    }
    incidents.open(tenant, CORRELATION, incident, reasons);
  }

  /** The incident's first live run, once it exists. */
  public UUID awaitLiveRun(UUID incident) {
    await(() -> liveRun(incident) != null);
    return liveRun(incident);
  }

  private UUID liveRun(UUID incident) {
    return engine.runs(tenant, incident).stream()
        .filter(run -> run.mode() == RunMode.LIVE)
        .map(RunView::id)
        .findFirst()
        .orElse(null);
  }

  /** SL-O-21: Customer Care added to the informed teams of rule {@code critical-service}. */
  public void changeRouting() {
    RuleSetView current = routing.ruleSet(tenant).orElseThrow();
    List<RoutingRule> rules =
        current.rules().stream()
            .map(
                rule ->
                    rule.ruleKey().equals("critical-service")
                        ? new RoutingRule(
                            rule.ruleKey(),
                            rule.name(),
                            rule.conditions(),
                            rule.severity(),
                            rule.ownerMode(),
                            rule.ownerTeamKey(),
                            List.of("customer-care"),
                            rule.informAffectedServiceOwners())
                        : rule)
            .toList();
    routing.saveRuleSet(tenant, admin, current.revision(), rules);
  }

  /** Saves the content as the open draft's next revision (a draft is started first); answers it. */
  public long saveDraft(ObjectNode content) {
    if (revision == 0) {
      revision = workflows.openDraft(tenant, admin).draft().revision();
    }
    revision =
        workflows.saveDraft(tenant, admin, revision, DemoContents.JSON.writeValueAsString(content));
    return revision;
  }

  /** Version 1 with {@code draft_changes_for_version_2} applied (DD-F-06). */
  public static ObjectNode draftOfVersion2() {
    return DemoContents.version2();
  }

  /** A valid draft that loops through a Wait step and a Notification step without end. */
  public static ObjectNode loopDraft() {
    ObjectNode content = DemoContents.version1();
    ArrayNode steps = content.putArray("steps");
    steps.add(
        DemoContents.JSON.readTree(
            "{\"step_id\": \"s-trigger\", \"type\": \"trigger\", \"label\": \"Incident created or"
                + " reopened\", \"position\": {\"x\": 0, \"y\": 0}, \"parameters\": {\"event\":"
                + " \"incident_created_or_reopened\"}}"));
    steps.add(
        DemoContents.JSON.readTree(
            "{\"step_id\": \"s-wait\", \"type\": \"wait\", \"label\": \"Wait\", \"position\":"
                + " {\"x\": 220, \"y\": 0}, \"parameters\": {\"mode\": \"duration\", \"duration\":"
                + " 1}}"));
    steps.add(
        DemoContents.JSON.readTree(
            "{\"step_id\": \"s-notify\", \"type\": \"notification\", \"label\": \"Notify\","
                + " \"position\": {\"x\": 440, \"y\": 0}, \"parameters\": {\"recipients\":"
                + " [\"owner_team\"]}}"));
    ArrayNode connections = content.putArray("connections");
    String[][] links = {
      {"s-trigger", "next", "s-wait"},
      {"s-wait", "event_received", "s-notify"},
      {"s-wait", "timed_out", "s-notify"},
      {"s-notify", "sent", "s-wait"},
      {"s-notify", "failed", "s-wait"}
    };
    for (String[] link : links) {
      ObjectNode connection = connections.addObject();
      connection.put("from_step_id", link[0]);
      connection.put("from_output", link[1]);
      connection.put("to_step_id", link[2]);
    }
    return content;
  }

  public UUID replay(UUID incident, TestReplaySubject subject, long number) {
    return workflows.startTestReplay(tenant, admin, incident, subject, number);
  }

  public TestReplayView result(UUID replay) {
    return workflows.testReplay(tenant, replay).orElseThrow();
  }

  /** The result once it is no longer {@code running}, waiting at most {@code wait}. */
  public TestReplayView awaitFinished(UUID replay, Duration wait) {
    await(() -> result(replay).state() != TestReplayState.RUNNING, wait);
    return result(replay);
  }

  public TestReplayView awaitFinished(UUID replay) {
    return awaitFinished(replay, WAIT);
  }

  public static void await(BooleanSupplier condition) {
    await(condition, WAIT);
  }

  public static void await(BooleanSupplier condition, Duration wait) {
    long deadline = System.nanoTime() + wait.toNanos();
    while (!condition.getAsBoolean()) {
      assertThat(System.nanoTime()).as("condition met within %s", wait).isLessThan(deadline);
      IntakeFixture.sleep(Duration.ofMillis(50));
    }
  }

  @Override
  public void close() {
    demo.close();
  }
}
