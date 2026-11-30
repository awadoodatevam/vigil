package vigil.engine;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.incidents.api.IncidentView;
import vigil.knowledge.api.SearchOutcome;
import vigil.knowledge.api.SimilarityResultView;
import vigil.routing.api.EscalationLevel;
import vigil.routing.api.RoutingResult;
import vigil.shared.Completed.ResultRef;
import vigil.shared.StepCall.StepType;

/**
 * The test-mode steps (DM-R-46 to DM-R-49, PM-M12-09; P-36 spec Section 6.3 item 4): every step of
 * a test-mode run is computed here from the run's own step executions, the stored results of the
 * source incident's first live run and the read-only reads of DM-R-48, with the notes of DC-TX-09.
 */
final class TestModeSteps {

  static final String STORED = "Stored result of the original run.";
  static final String NO_STORED = "No stored result.";
  private static final int NOTE_MAX = 300;
  private static final String STORED_ID = "stored_step_execution_id";
  private static final String PROPOSAL = "simulated_proposal";
  private static final String LEVEL = "simulated_level";
  private static final String APPROVED = "approved";
  private static final String NEXT = "next";

  /** The read-only reads of DM-R-48 (complete list) except the incident and the engine's own. */
  interface Reads {

    /** vigil-knowledge: the source incident's latest similarity search result. */
    Optional<SimilarityResultView> latestSearchResult();

    /** vigil-actions: whether the registered action exists and is active. */
    boolean actionActive(String actionKey);

    /** vigil-servicemap: the target of the component. */
    Optional<String> target(String componentKey);

    /** vigil-routing: the levels of the current escalation policy. */
    List<EscalationLevel> escalationLevels();

    /** vigil-identity: the team's name, or empty when the team has no record. */
    Optional<String> teamName(String teamKey);
  }

  /**
   * What a test-mode step is computed from.
   *
   * @param content the test run's content
   * @param now the simulated clock at the step's start
   * @param clockStart the start of the simulated clock (the source incident's {@code stable_at})
   * @param incident the source incident
   * @param routing the dry-run result of the test run
   * @param earlier the test run's step executions before this one, in {@code started_at} order
   * @param stored the {@code completed} step executions of the source incident's first live run, in
   *     {@code started_at} order, then id
   * @param storedContent that live run's content ({@code null} when there is none)
   */
  record Context(
      RunContent content,
      Instant now,
      Instant clockStart,
      IncidentView incident,
      RoutingResult routing,
      List<StepExecutionView> earlier,
      List<StepExecutionView> stored,
      RunContent storedContent,
      Reads reads) {}

  /**
   * A computed step: its named output, note ({@code null} for none), the simulated time at which it
   * ends, its step state (JSON text or {@code null}), result reference and refusal reason.
   */
  record Outcome(
      String namedOutput,
      String note,
      Instant endsAt,
      String stepState,
      ResultRef resultRef,
      String refusalReason) {}

  private TestModeSteps() {}

  /** The outcome of the step in test mode. */
  static Outcome step(RunContent.Step step, Context context) {
    JsonNode parameters = step.parameters();
    Instant now = context.now();
    return switch (step.type()) {
      case TRIGGER -> new Outcome(NEXT, null, now, null, null, null);
      case CONDITION ->
          new Outcome(
              Conditions.output(conditionIncident(context), parameters),
              null,
              now,
              null,
              null,
              null);
      case DIAGNOSTIC -> stored(step, context, "failed");
      case AI_TASK ->
          stored(
              step,
              context,
              "SL-T-2".equals(parameters.path("task").asString("")) ? "done" : "unavailable");
      case RECOVERY_CHECK -> stored(step, context, "not_recovered");
      case APPROVAL -> approval(step, context);
      case ACTION -> action(step, context);
      case ESCALATION -> escalation(step, context);
      case NOTIFICATION ->
          new Outcome(
              "sent",
              cut(
                  "Simulated: would notify "
                      + teamNames(recipients(parameters, context), context)
                      + "."),
              now,
              null,
              null,
              null);
      case TICKET -> new Outcome("done", "Simulated: no ticket change.", now, null, null, null);
      case WAIT -> waitStep(parameters, context);
    };
  }

  // Condition (DM-R-46).

  /**
   * The source incident with severity, owner team and informed teams of the dry run, {@code
   * acknowledged} at the simulated clock and the simulated escalation level.
   */
  static IncidentView conditionIncident(Context context) {
    IncidentView i = context.incident();
    RoutingResult r = context.routing();
    Instant acknowledged =
        i.acknowledgedAt() != null && !context.now().isBefore(i.acknowledgedAt())
            ? i.acknowledgedAt()
            : null;
    return new IncidentView(
        i.id(),
        i.sequence(),
        i.number(),
        i.title(),
        i.state(),
        i.stateChangedAt(),
        i.firstAlertFiredAt(),
        i.lastAlertJoinedAt(),
        i.stableAt(),
        i.alertCount(),
        i.alertTypes(),
        i.alertSources(),
        i.hypothesisComponentKey(),
        i.hypothesis(),
        i.hypothesisComputationId(),
        i.affectedServices(),
        r.severity(),
        r.ownerTeamKey(),
        List.copyOf(new TreeSet<>(r.informedTeamKeys())),
        i.assignmentEvaluationId(),
        i.assignmentFrozen(),
        level(context.earlier()),
        acknowledged,
        acknowledged == null ? null : i.acknowledgedBy(),
        i.aiStatus(),
        i.aiUnavailableReason(),
        i.aiStatusChangedAt(),
        i.aiLastRequestGroupId(),
        i.resolvedAt(),
        i.resolvedByVerificationId(),
        i.closedAt(),
        i.mergedIntoIncidentId(),
        i.reopenCount(),
        i.createdAt(),
        i.updatedAt());
  }

  // Stored results (DM-R-48).

  /** The next unused stored result of the step's type (and task), or the output without one. */
  private static Outcome stored(RunContent.Step step, Context context, String withoutOutput) {
    Optional<StepExecutionView> found = nextStored(step, context);
    if (found.isEmpty()) {
      return new Outcome(withoutOutput, NO_STORED, context.now(), null, null, null);
    }
    StepExecutionView stored = found.get();
    Duration took = Duration.between(stored.startedAt(), stored.finishedAt());
    if (took.isNegative()) {
      took = Duration.ZERO;
    }
    return new Outcome(
        stored.namedOutput(),
        STORED,
        context.now().plus(took),
        RunContent.JSON.writeValueAsString(
            RunContent.JSON.createObjectNode().put(STORED_ID, stored.id().toString())),
        stored.resultRef(),
        null);
  }

  private static Optional<StepExecutionView> nextStored(RunContent.Step step, Context context) {
    Set<String> used = new HashSet<>();
    for (StepExecutionView execution : context.earlier()) {
      String id = state(execution).path(STORED_ID).asString(null);
      if (id != null) {
        used.add(id);
      }
    }
    String task =
        step.type() == StepType.AI_TASK ? step.parameters().path("task").asString(null) : null;
    return context.stored().stream()
        .filter(execution -> execution.state() == StepExecutionState.COMPLETED)
        .filter(execution -> execution.stepType() == step.type())
        .filter(execution -> !used.contains(execution.id().toString()))
        .filter(execution -> task == null || task.equals(storedTask(execution, context)))
        .findFirst();
  }

  private static String storedTask(StepExecutionView execution, Context context) {
    if (context.storedContent() == null) {
      return null;
    }
    return context
        .storedContent()
        .step(execution.stepId())
        .map(s -> s.parameters().path("task").asString(null))
        .orElse(null);
  }

  // Approval (DM-R-29, DM-R-49).

  private static Outcome approval(RunContent.Step step, Context context) {
    Optional<StepExecutionView> first =
        context.earlier().stream()
            .filter(execution -> execution.stepType() == StepType.APPROVAL)
            .findFirst();
    boolean proposal =
        first.isPresent()
            ? state(first.get()).path(PROPOSAL).asBoolean(false)
            : simulatedProposal(context);
    String stepState =
        first.isPresent()
            ? null
            : RunContent.JSON.writeValueAsString(
                RunContent.JSON.createObjectNode().put(PROPOSAL, proposal));
    if (!proposal) {
      return new Outcome(
          "rejected", "No action would be proposed.", context.now(), stepState, null, null);
    }
    List<String> eligible = new ArrayList<>();
    step.parameters().path("eligible_teams").forEach(team -> eligible.add(team.asString("")));
    String note = "Simulated approval. Eligible: " + teamNames(eligible, context) + ".";
    if (first.isPresent()) {
      note += " The approver must differ from the approvers of earlier Approval steps.";
    }
    return new Outcome(APPROVED, cut(note), context.now(), stepState, null, null);
  }

  /** DM-R-29's conditions, with the reads and in the order of the live proposal. */
  static boolean simulatedProposal(Context context) {
    Optional<SimilarityResultView> found = context.reads().latestSearchResult();
    if (found.isEmpty()
        || found.get().outcome() != SearchOutcome.MATCH
        || found.get().fixActionKey() == null) {
      return false;
    }
    if (!context.reads().actionActive(found.get().fixActionKey())) {
      return false;
    }
    String component = context.incident().hypothesisComponentKey();
    return component != null && context.reads().target(component).isPresent();
  }

  // Action (DM-R-31).

  private static final UUID SIMULATED = new UUID(0, 0);

  private static Outcome action(RunContent.Step step, Context context) {
    boolean proposal =
        context.earlier().stream()
            .filter(execution -> execution.stepType() == StepType.APPROVAL)
            .findFirst()
            .map(execution -> state(execution).path(PROPOSAL).asBoolean(false))
            .orElse(false);
    Optional<UUID> lastExecuted =
        context.earlier().stream()
            .filter(execution -> execution.stepType() == StepType.ACTION)
            .filter(execution -> execution.state() == StepExecutionState.COMPLETED)
            .filter(execution -> execution.refusalReason() == null)
            .reduce((a, b) -> b)
            .map(StepExecutionView::id);
    Optional<String> refusal =
        ActionGuard.refusalFor(
            context.content(),
            step.stepId(),
            context.earlier(),
            proposal ? Optional.of(SIMULATED) : Optional.empty(),
            lastExecuted,
            approval -> true);
    if (refusal.isPresent()) {
      return new Outcome(
          "failed",
          cut("Refused: " + refusal.get() + "."),
          context.now(),
          null,
          null,
          refusal.get());
    }
    return stored(step, context, "failed");
  }

  // Escalation (DM-S-08, DM-R-49).

  private static Outcome escalation(RunContent.Step step, Context context) {
    long level = level(context.earlier());
    List<EscalationLevel> levels =
        context.reads().escalationLevels().stream()
            .sorted(Comparator.comparingLong(EscalationLevel::level))
            .toList();
    Instant t = context.now();
    List<String> sentences = new ArrayList<>();
    if ("escalate_now".equals(step.parameters().path("mode").asString(""))) {
      Optional<EscalationLevel> to =
          levels.stream()
              .filter(l -> l.level() > level)
              .findFirst()
              .or(() -> levels.isEmpty() ? Optional.empty() : Optional.of(levels.getLast()));
      if (to.isEmpty()) {
        return escalated(level, null, t);
      }
      sentences.add(
          "Simulated escalation to level "
              + to.get().level()
              + ": "
              + teamNames(to.get().teamKeys(), context)
              + ".");
      return escalated(to.get().level(), String.join(" ", sentences), t);
    }
    Instant acknowledged = context.incident().acknowledgedAt();
    if (acknowledged != null && !acknowledged.isAfter(t)) {
      return escalated(level, "Already acknowledged; no escalation.", t);
    }
    long timer = step.parameters().path("timer").asLong(0);
    long current = level;
    for (EscalationLevel next : levels) {
      if (next.level() <= current) {
        continue;
      }
      Instant until = t.plusSeconds(timer);
      if (acknowledged != null && !acknowledged.isAfter(until)) {
        sentences.add("Acknowledged at " + offset(acknowledged, context) + ".");
        t = acknowledged;
        break;
      }
      t = until;
      current = next.level();
      sentences.add(
          "Simulated escalation to level "
              + current
              + ": "
              + teamNames(next.teamKeys(), context)
              + " (not acknowledged within "
              + seconds(timer)
              + ").");
    }
    return escalated(current, sentences.isEmpty() ? null : String.join(" ", sentences), t);
  }

  private static Outcome escalated(long level, String note, Instant endsAt) {
    return new Outcome(
        NEXT,
        note == null ? null : cut(note),
        endsAt,
        RunContent.JSON.writeValueAsString(RunContent.JSON.createObjectNode().put(LEVEL, level)),
        null,
        null);
  }

  /** The simulated escalation level: that of the latest Escalation step execution, else 0. */
  static long level(List<StepExecutionView> earlier) {
    long level = 0;
    for (StepExecutionView execution : earlier) {
      if (execution.stepType() == StepType.ESCALATION) {
        level = state(execution).path(LEVEL).asLong(level);
      }
    }
    return level;
  }

  // Notification.

  private static List<String> recipients(JsonNode parameters, Context context) {
    List<String> keys = new ArrayList<>();
    for (JsonNode recipient : parameters.path("recipients")) {
      switch (recipient.asString("")) {
        case "owner_team" -> {
          if (context.routing().ownerTeamKey() != null) {
            keys.add(context.routing().ownerTeamKey());
          }
        }
        case "informed_parties" -> keys.addAll(context.routing().informedTeamKeys());
        case "named_teams" ->
            parameters.path("named_teams").forEach(team -> keys.add(team.asString("")));
        default -> {}
      }
    }
    return keys;
  }

  // Wait (DM-S-11, DM-R-49).

  private static Outcome waitStep(JsonNode parameters, Context context) {
    Instant now = context.now();
    if (!"until_event".equals(parameters.path("mode").asString(""))) {
      long duration = parameters.path("duration").asLong(0);
      return new Outcome(
          "timed_out",
          "Simulated wait of " + seconds(duration) + ".",
          now.plusSeconds(duration),
          null,
          null,
          null);
    }
    long timeout = parameters.path("timeout").asLong(0);
    Instant acknowledged = context.incident().acknowledgedAt();
    if (acknowledged != null && !acknowledged.isAfter(now.plusSeconds(timeout))) {
      Instant at = acknowledged.isAfter(now) ? acknowledged : now;
      return new Outcome(
          "event_received",
          "Acknowledged at " + offset(acknowledged, context) + ".",
          at,
          null,
          null,
          null);
    }
    return new Outcome(
        "timed_out",
        "Timed out after " + seconds(timeout) + ".",
        now.plusSeconds(timeout),
        null,
        null,
        null);
  }

  // Texts (DC-TX-09, DC-U-07 (3)).

  /** Team names in the order of their keys, a team without a record by its key, joined. */
  static String teamNames(List<String> teamKeys, Context context) {
    TreeSet<String> keys = new TreeSet<>(teamKeys);
    if (keys.isEmpty()) {
      return "none";
    }
    List<String> names = new ArrayList<>();
    for (String key : keys) {
      names.add(context.reads().teamName(key).orElse(key));
    }
    return String.join(", ", names);
  }

  /** A duration as "{n} s", thousands grouped by commas. */
  static String seconds(long seconds) {
    DecimalFormat format =
        new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.ROOT));
    return format.format(seconds) + " s";
  }

  /** "+{m}:{ss}" from the clock start, whole seconds rounded down. */
  static String offset(Instant at, Context context) {
    long millis = Duration.between(context.clockStart(), at).toMillis();
    long seconds = Math.floorDiv(millis, 1000L);
    return "+"
        + Math.floorDiv(seconds, 60L)
        + ":"
        + String.format(Locale.ROOT, "%02d", Math.floorMod(seconds, 60L));
  }

  /** The note cut to 300 characters (code points). */
  static String cut(String text) {
    if (text.codePointCount(0, text.length()) <= NOTE_MAX) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, NOTE_MAX));
  }

  private static JsonNode state(StepExecutionView execution) {
    return execution.stepState() == null
        ? RunContent.JSON.createObjectNode()
        : RunContent.JSON.readTree(execution.stepState());
  }
}
