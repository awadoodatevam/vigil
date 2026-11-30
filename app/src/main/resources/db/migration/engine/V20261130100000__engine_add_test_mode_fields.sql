-- vigil-engine (PM-M12-09): the test-mode fields of amendment BP-A-36, DM-E-50 routing_result and DM-E-51 simulated_at.
ALTER TABLE engine.workflow_run ADD COLUMN routing_result jsonb;
ALTER TABLE engine.workflow_run ADD CONSTRAINT workflow_run_routing_result_test CHECK ((mode = 'test') = (routing_result IS NOT NULL));
ALTER TABLE engine.step_execution ADD COLUMN simulated_at timestamptz;
