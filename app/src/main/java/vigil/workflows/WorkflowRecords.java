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
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.workflows.api.DraftState;
import vigil.workflows.api.ValidationViolation;
import vigil.workflows.api.VersionOrigin;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowVersionView;
import vigil.workflows.api.WorkflowView;

/** The tables of {@code workflows}; every statement filters by {@code tenant_id}. */
@Component
class WorkflowRecords {

  private static final String VERSION_COLUMNS =
      "v.id, v.workflow_id, v.number, v.content::text AS content, v.origin, v.origin_ref,"
          + " v.published_by_kind, v.published_by_user_id, v.published_by_module,"
          + " v.published_at, v.change_list::text AS change_list";

  private static final String DRAFT_COLUMNS =
      "id, workflow_id, base_version_id, content::text AS content, revision, state,"
          + " created_by_kind, created_by_user_id, created_by_module, updated_by_kind,"
          + " updated_by_user_id, updated_by_module, published_version_id";

  private final JdbcClient jdbc;

  WorkflowRecords(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  void insertWorkflow(TenantId tenantId, UUID id, String name, UUID activeVersionId, Instant now) {
    jdbc.sql(
            "INSERT INTO workflows.workflow (id, tenant_id, created_at, updated_at, name,"
                + " active_version_id) VALUES (:id, :t, :now, :now, :name, :active)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("name", name)
        .param("active", activeVersionId)
        .update();
  }

  void insertVersion(
      TenantId tenantId,
      UUID id,
      UUID workflowId,
      long number,
      String contentJson,
      VersionOrigin origin,
      UUID originRef,
      Actor publishedBy,
      String changeListJson,
      Instant now) {
    jdbc.sql(
            "INSERT INTO workflows.workflow_version (id, tenant_id, created_at, workflow_id,"
                + " number, content, origin, origin_ref, published_by_kind, published_by_user_id,"
                + " published_by_module, published_at, change_list) VALUES (:id, :t, :now,"
                + " :workflow, :number, CAST(:content AS jsonb), :origin, :originRef, :kind,"
                + " :userId, :module, :now, CAST(:changeList AS jsonb))")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("workflow", workflowId)
        .param("number", number)
        .param("content", contentJson)
        .param("origin", origin.key())
        .param("originRef", originRef)
        .param("kind", publishedBy.kind() == Actor.Kind.USER ? "user" : "module")
        .param("userId", publishedBy.userId())
        .param("module", publishedBy.module())
        .param("changeList", changeListJson)
        .update();
  }

  Optional<WorkflowView> workflow(TenantId tenantId) {
    return jdbc.sql(
            "SELECT id, name, active_version_id FROM workflows.workflow WHERE tenant_id = :t")
        .param("t", tenantId.value())
        .query(
            (rs, row) ->
                new WorkflowView(
                    rs.getObject("id", UUID.class),
                    rs.getString("name"),
                    rs.getObject("active_version_id", UUID.class)))
        .optional();
  }

  Optional<WorkflowVersionView> version(TenantId tenantId, UUID versionId) {
    return jdbc.sql(
            "SELECT "
                + VERSION_COLUMNS
                + " FROM workflows.workflow_version v WHERE v.tenant_id = :t AND v.id = :id")
        .param("t", tenantId.value())
        .param("id", versionId)
        .query(WorkflowRecords::version)
        .optional();
  }

  Optional<WorkflowVersionView> activeVersion(TenantId tenantId) {
    return jdbc.sql(
            "SELECT "
                + VERSION_COLUMNS
                + " FROM workflows.workflow w JOIN workflows.workflow_version v"
                + " ON v.tenant_id = w.tenant_id AND v.id = w.active_version_id"
                + " WHERE w.tenant_id = :t")
        .param("t", tenantId.value())
        .query(WorkflowRecords::version)
        .optional();
  }

  /** The workflow row, locked until the transaction ends ({@code SELECT … FOR UPDATE}). */
  Optional<WorkflowView> lockWorkflow(TenantId tenantId) {
    return jdbc.sql(
            "SELECT id, name, active_version_id FROM workflows.workflow WHERE tenant_id = :t"
                + " FOR UPDATE")
        .param("t", tenantId.value())
        .query(
            (rs, row) ->
                new WorkflowView(
                    rs.getObject("id", UUID.class),
                    rs.getString("name"),
                    rs.getObject("active_version_id", UUID.class)))
        .optional();
  }

  void setActiveVersion(TenantId tenantId, UUID workflowId, UUID versionId, Instant now) {
    jdbc.sql(
            "UPDATE workflows.workflow SET active_version_id = :v, updated_at = :now"
                + " WHERE tenant_id = :t AND id = :id")
        .param("v", versionId)
        .param("now", Timestamp.from(now))
        .param("t", tenantId.value())
        .param("id", workflowId)
        .update();
  }

  /** Every version, newest first. */
  List<WorkflowVersionView> versions(TenantId tenantId) {
    return jdbc.sql(
            "SELECT "
                + VERSION_COLUMNS
                + " FROM workflows.workflow_version v WHERE v.tenant_id = :t"
                + " ORDER BY v.number DESC")
        .param("t", tenantId.value())
        .query(WorkflowRecords::version)
        .list();
  }

  Optional<WorkflowVersionView> versionByNumber(TenantId tenantId, long number) {
    return jdbc.sql(
            "SELECT "
                + VERSION_COLUMNS
                + " FROM workflows.workflow_version v WHERE v.tenant_id = :t AND v.number = :n")
        .param("t", tenantId.value())
        .param("n", number)
        .query(WorkflowRecords::version)
        .optional();
  }

  /** The open draft of the tenant's workflow (DM-E46-R1: at most one). */
  Optional<WorkflowDraftView> openDraft(TenantId tenantId) {
    return jdbc.sql(
            "SELECT "
                + DRAFT_COLUMNS
                + " FROM workflows.workflow_draft WHERE tenant_id = :t AND state = 'open'")
        .param("t", tenantId.value())
        .query(WorkflowRecords::draft)
        .optional();
  }

  void insertDraft(TenantId tenantId, WorkflowDraftView draft, Instant now) {
    jdbc.sql(
            "INSERT INTO workflows.workflow_draft (id, tenant_id, created_at, updated_at,"
                + " workflow_id, base_version_id, content, revision, state, created_by_kind,"
                + " created_by_user_id, created_by_module, updated_by_kind, updated_by_user_id,"
                + " updated_by_module, published_version_id) VALUES (:id, :t, :now, :now,"
                + " :workflow, :base, CAST(:content AS jsonb), :revision, :state, :ck, :cu, :cm,"
                + " :uk, :uu, :um, NULL)")
        .param("id", draft.id())
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("workflow", draft.workflowId())
        .param("base", draft.baseVersionId())
        .param("content", draft.contentJson())
        .param("revision", draft.revision())
        .param("state", draft.state().key())
        .param("ck", kind(draft.createdBy()))
        .param("cu", draft.createdBy().userId())
        .param("cm", draft.createdBy().module())
        .param("uk", kind(draft.updatedBy()))
        .param("uu", draft.updatedBy().userId())
        .param("um", draft.updatedBy().module())
        .update();
  }

  /** DM-SM06-T2: the new content and revision, saved by {@code user}. */
  void saveDraft(
      TenantId tenantId, UUID draftId, String contentJson, long revision, Actor user, Instant now) {
    jdbc.sql(
            "UPDATE workflows.workflow_draft SET content = CAST(:content AS jsonb),"
                + " revision = :revision, updated_at = :now, updated_by_kind = :uk,"
                + " updated_by_user_id = :uu, updated_by_module = :um"
                + " WHERE tenant_id = :t AND id = :id AND state = 'open'")
        .param("content", contentJson)
        .param("revision", revision)
        .param("now", Timestamp.from(now))
        .param("uk", kind(user))
        .param("uu", user.userId())
        .param("um", user.module())
        .param("t", tenantId.value())
        .param("id", draftId)
        .update();
  }

  /** DM-SM06-T3: the draft {@code published} with its version. */
  void markPublished(TenantId tenantId, UUID draftId, UUID versionId, Instant now) {
    jdbc.sql(
            "UPDATE workflows.workflow_draft SET state = 'published', published_version_id = :v,"
                + " updated_at = :now WHERE tenant_id = :t AND id = :id AND state = 'open'")
        .param("v", versionId)
        .param("now", Timestamp.from(now))
        .param("t", tenantId.value())
        .param("id", draftId)
        .update();
  }

  void insertValidationResult(
      TenantId tenantId,
      UUID id,
      UUID draftId,
      long draftRevision,
      boolean valid,
      String violationsJson,
      Instant now) {
    jdbc.sql(
            "INSERT INTO workflows.validation_result (id, tenant_id, created_at, draft_id,"
                + " draft_revision, valid, violations, validated_at) VALUES (:id, :t, :now,"
                + " :draft, :revision, :valid, CAST(:violations AS jsonb), :now)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("draft", draftId)
        .param("revision", draftRevision)
        .param("valid", valid)
        .param("violations", violationsJson)
        .update();
  }

  /** The violations of a stored validation result in their stored order (DM-E-48). */
  List<ValidationViolation> violations(TenantId tenantId, UUID validationResultId) {
    String json =
        jdbc.sql(
                "SELECT violations::text FROM workflows.validation_result"
                    + " WHERE tenant_id = :t AND id = :id")
            .param("t", tenantId.value())
            .param("id", validationResultId)
            .query(String.class)
            .optional()
            .orElse("[]");
    List<ValidationViolation> violations = new ArrayList<>();
    for (JsonNode violation : WorkflowPartCheck.JSON.readTree(json)) {
      violations.add(
          new ValidationViolation(
              text(violation, "rule"),
              text(violation, "step_id"),
              text(violation, "output"),
              text(violation, "message")));
    }
    return violations;
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || !value.isString() ? null : value.stringValue();
  }

  private static String kind(Actor actor) {
    return actor.kind() == Actor.Kind.USER ? "user" : "module";
  }

  private static Actor actor(ResultSet rs, String field) throws SQLException {
    return rs.getString(field + "_kind").equals("user")
        ? Actor.user(rs.getObject(field + "_user_id", UUID.class))
        : Actor.module(rs.getString(field + "_module"));
  }

  private static WorkflowDraftView draft(ResultSet rs, int row) throws SQLException {
    return new WorkflowDraftView(
        rs.getObject("id", UUID.class),
        rs.getObject("workflow_id", UUID.class),
        rs.getObject("base_version_id", UUID.class),
        rs.getString("content"),
        rs.getLong("revision"),
        DraftState.fromKey(rs.getString("state")).orElseThrow(),
        actor(rs, "created_by"),
        actor(rs, "updated_by"),
        rs.getObject("published_version_id", UUID.class));
  }

  private static WorkflowVersionView version(ResultSet rs, int row) throws SQLException {
    return new WorkflowVersionView(
        rs.getObject("id", UUID.class),
        rs.getObject("workflow_id", UUID.class),
        rs.getLong("number"),
        rs.getString("content"),
        VersionOrigin.fromKey(rs.getString("origin")).orElseThrow(),
        rs.getObject("origin_ref", UUID.class),
        rs.getString("published_by_kind").equals("user")
            ? Actor.user(rs.getObject("published_by_user_id", UUID.class))
            : Actor.module(rs.getString("published_by_module")),
        rs.getTimestamp("published_at").toInstant(),
        rs.getString("change_list"));
  }
}
