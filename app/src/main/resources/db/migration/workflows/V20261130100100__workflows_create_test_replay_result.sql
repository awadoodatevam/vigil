-- vigil-workflows (PM-M11-08): the test replay result (DM-E-49).
CREATE TABLE workflows.test_replay_result (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL,
  created_at timestamptz NOT NULL,
  updated_at timestamptz NOT NULL,
  source_incident_id uuid NOT NULL,
  subject_kind varchar(40) NOT NULL CHECK (subject_kind IN ('version', 'draft')),
  version_id uuid REFERENCES workflows.workflow_version (id),
  draft_id uuid REFERENCES workflows.workflow_draft (id),
  draft_revision bigint CHECK (draft_revision >= 1),
  validation_result_id uuid REFERENCES workflows.validation_result (id),
  routing_evaluation_id uuid,
  test_run_id uuid,
  state varchar(40) NOT NULL CHECK (state IN ('running', 'completed', 'failed')),
  path jsonb NOT NULL,
  started_by_kind varchar(40) NOT NULL CHECK (started_by_kind IN ('user', 'module')),
  started_by_user_id uuid,
  started_by_module varchar(40),
  started_at timestamptz NOT NULL,
  finished_at timestamptz,
  failure_reason varchar(300),
  CHECK ((subject_kind = 'version') = (version_id IS NOT NULL)),
  CHECK ((subject_kind = 'draft') = (draft_id IS NOT NULL)),
  CHECK ((subject_kind = 'draft') = (draft_revision IS NOT NULL)),
  CHECK ((state = 'failed') = (failure_reason IS NOT NULL)),
  CHECK ((state <> 'running') = (finished_at IS NOT NULL)),
  CHECK ((started_by_kind = 'user' AND started_by_user_id IS NOT NULL AND started_by_module IS NULL) OR (started_by_kind = 'module' AND started_by_module IS NOT NULL AND started_by_user_id IS NULL))
);
CREATE INDEX test_replay_result_incident ON workflows.test_replay_result (tenant_id, source_incident_id);
GRANT SELECT, INSERT, UPDATE ON workflows.test_replay_result TO vigil_app;
