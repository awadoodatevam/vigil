package vigil.workflows;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.shared.Actor;
import vigil.shared.StepCall.StepType;
import vigil.shared.TenantId;
import vigil.workflows.api.TestReplayState;
import vigil.workflows.api.TestReplaySubject;

/** The table {@code workflows.test_replay_result} (DM-E-49); every statement filters by tenant. */
@Component
class TestReplayRecords {

  private static final String COLUMNS =
      "id, source_incident_id, subject_kind, version_id, draft_id, draft_revision,"
          + " validation_result_id, routing_evaluation_id, test_run_id, state, path::text AS path,"
          + " started_by_kind, started_by_user_id, started_by_module, started_at, finished_at,"
          + " failure_reason";

  /** A stored path step (DM-E-49 {@code path}); {@code note} {@code null} for none. */
  record PathStep(
      String stepId, StepType stepType, String namedOutput, String note, Instant simulatedAt) {}

  /** A stored result. */
  record Row(
      UUID id,
      UUID sourceIncidentId,
      TestReplaySubject subjectKind,
      UUID versionId,
      UUID draftId,
      Long draftRevision,
      UUID validationResultId,
      UUID routingEvaluationId,
      UUID testRunId,
      TestReplayState state,
      List<PathStep> path,
      Actor startedBy,
      Instant startedAt,
      Instant finishedAt,
      String failureReason) {}

  private final JdbcClient jdbc;

  TestReplayRecords(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Inserts the result with an empty path; {@code finishedAt} set exactly when not running. */
  void insert(TenantId tenantId, Row row, Instant now) {
    Actor by = row.startedBy();
    jdbc.sql(
            "INSERT INTO workflows.test_replay_result (id, tenant_id, created_at, updated_at,"
                + " source_incident_id, subject_kind, version_id, draft_id, draft_revision,"
                + " validation_result_id, routing_evaluation_id, test_run_id, state, path,"
                + " started_by_kind, started_by_user_id, started_by_module, started_at,"
                + " finished_at, failure_reason) VALUES (:id, :t, :now, :now, :incident, :kind,"
                + " :version, :draft, :revision, :validation, :evaluation, :run, :state,"
                + " CAST('[]' AS jsonb), :byKind, :byUser, :byModule, :startedAt, :finishedAt,"
                + " :reason)")
        .param("id", row.id())
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("incident", row.sourceIncidentId())
        .param("kind", row.subjectKind().key())
        .param("version", row.versionId())
        .param("draft", row.draftId())
        .param("revision", row.draftRevision())
        .param("validation", row.validationResultId())
        .param("evaluation", row.routingEvaluationId())
        .param("run", row.testRunId())
        .param("state", row.state().key())
        .param("byKind", by.kind() == Actor.Kind.USER ? "user" : "module")
        .param("byUser", by.userId())
        .param("byModule", by.module())
        .param("startedAt", Timestamp.from(row.startedAt()))
        .param("finishedAt", row.finishedAt() == null ? null : Timestamp.from(row.finishedAt()))
        .param("reason", row.failureReason())
        .update();
  }

  void setTestRun(TenantId tenantId, UUID id, UUID runId, Instant now) {
    jdbc.sql(
            "UPDATE workflows.test_replay_result SET test_run_id = :run, updated_at = :now"
                + " WHERE tenant_id = :t AND id = :id")
        .param("run", runId)
        .param("now", Timestamp.from(now))
        .param("t", tenantId.value())
        .param("id", id)
        .update();
  }

  /** DM-SM-16: a {@code running} result ends with its path; false when it is not running. */
  boolean finish(
      TenantId tenantId,
      UUID id,
      TestReplayState state,
      List<PathStep> path,
      String failureReason,
      Instant now) {
    return jdbc.sql(
                "UPDATE workflows.test_replay_result SET state = :state,"
                    + " path = CAST(:path AS jsonb), failure_reason = :reason,"
                    + " finished_at = :now, updated_at = :now"
                    + " WHERE tenant_id = :t AND id = :id AND state = 'running'")
            .param("state", state.key())
            .param("path", pathJson(path))
            .param("reason", failureReason)
            .param("now", Timestamp.from(now))
            .param("t", tenantId.value())
            .param("id", id)
            .update()
        == 1;
  }

  Optional<Row> result(TenantId tenantId, UUID id) {
    return rows(tenantId, id, "");
  }

  /** The result, locked until the transaction ends. */
  Optional<Row> lock(TenantId tenantId, UUID id) {
    return rows(tenantId, id, " FOR UPDATE");
  }

  private Optional<Row> rows(TenantId tenantId, UUID id, String suffix) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM workflows.test_replay_result WHERE tenant_id = :t AND id = :id"
                + suffix)
        .param("t", tenantId.value())
        .param("id", id)
        .query(TestReplayRecords::row)
        .optional();
  }

  private static String pathJson(List<PathStep> path) {
    ArrayNode array = WorkflowPartCheck.JSON.createArrayNode();
    for (PathStep step : path) {
      ObjectNode node = array.addObject();
      node.put("step_id", step.stepId());
      node.put("step_type", step.stepType().key());
      node.put("named_output", step.namedOutput());
      node.put("note", step.note());
      node.put("simulated_at", step.simulatedAt() == null ? null : step.simulatedAt().toString());
    }
    return WorkflowPartCheck.JSON.writeValueAsString(array);
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value != null && value.isString() ? value.stringValue() : null;
  }

  private static Row row(ResultSet rs, int n) throws SQLException {
    List<PathStep> path = new ArrayList<>();
    for (JsonNode step : WorkflowPartCheck.JSON.readTree(rs.getString("path"))) {
      String type = text(step, "step_type");
      StepType stepType = null;
      for (StepType value : StepType.values()) {
        if (value.key().equals(type)) {
          stepType = value;
        }
      }
      String at = text(step, "simulated_at");
      path.add(
          new PathStep(
              text(step, "step_id"),
              stepType,
              text(step, "named_output"),
              text(step, "note"),
              at == null ? null : Instant.parse(at)));
    }
    Timestamp finished = rs.getTimestamp("finished_at");
    return new Row(
        rs.getObject("id", UUID.class),
        rs.getObject("source_incident_id", UUID.class),
        TestReplaySubject.fromKey(rs.getString("subject_kind")).orElseThrow(),
        rs.getObject("version_id", UUID.class),
        rs.getObject("draft_id", UUID.class),
        rs.getObject("draft_revision", Long.class),
        rs.getObject("validation_result_id", UUID.class),
        rs.getObject("routing_evaluation_id", UUID.class),
        rs.getObject("test_run_id", UUID.class),
        TestReplayState.fromKey(rs.getString("state")).orElseThrow(),
        List.copyOf(path),
        rs.getString("started_by_kind").equals("user")
            ? Actor.user(rs.getObject("started_by_user_id", UUID.class))
            : Actor.module(rs.getString("started_by_module")),
        rs.getTimestamp("started_at").toInstant(),
        finished == null ? null : finished.toInstant(),
        rs.getString("failure_reason"));
  }
}
