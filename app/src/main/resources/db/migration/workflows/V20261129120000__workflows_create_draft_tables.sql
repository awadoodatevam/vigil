-- vigil-workflows (PM-M11): the workflow draft (DM-E-46) and the validation result (DM-E-48).
CREATE TABLE workflows.workflow_draft (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL,
  created_at timestamptz NOT NULL,
  updated_at timestamptz NOT NULL,
  workflow_id uuid NOT NULL REFERENCES workflows.workflow (id),
  base_version_id uuid NOT NULL REFERENCES workflows.workflow_version (id),
  content jsonb NOT NULL,
  revision bigint NOT NULL CHECK (revision >= 1),
  state varchar(40) NOT NULL CHECK (state IN ('open', 'published')),
  created_by_kind varchar(40) NOT NULL CHECK (created_by_kind IN ('user', 'module')),
  created_by_user_id uuid,
  created_by_module varchar(40),
  updated_by_kind varchar(40) NOT NULL CHECK (updated_by_kind IN ('user', 'module')),
  updated_by_user_id uuid,
  updated_by_module varchar(40),
  published_version_id uuid REFERENCES workflows.workflow_version (id),
  CHECK ((state = 'published') = (published_version_id IS NOT NULL)),
  CHECK ((created_by_kind = 'user' AND created_by_user_id IS NOT NULL AND created_by_module IS NULL) OR (created_by_kind = 'module' AND created_by_module IS NOT NULL AND created_by_user_id IS NULL)),
  CHECK ((updated_by_kind = 'user' AND updated_by_user_id IS NOT NULL AND updated_by_module IS NULL) OR (updated_by_kind = 'module' AND updated_by_module IS NOT NULL AND updated_by_user_id IS NULL))
);
CREATE UNIQUE INDEX workflow_draft_one_open ON workflows.workflow_draft (tenant_id, workflow_id) WHERE state = 'open';
GRANT SELECT, INSERT, UPDATE ON workflows.workflow_draft TO vigil_app;

CREATE TABLE workflows.validation_result (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL,
  created_at timestamptz NOT NULL,
  draft_id uuid NOT NULL REFERENCES workflows.workflow_draft (id),
  draft_revision bigint NOT NULL CHECK (draft_revision >= 1),
  valid boolean NOT NULL,
  violations jsonb NOT NULL,
  validated_at timestamptz NOT NULL
);
CREATE INDEX validation_result_draft ON workflows.validation_result (tenant_id, draft_id);
GRANT SELECT, INSERT ON workflows.validation_result TO vigil_app;
