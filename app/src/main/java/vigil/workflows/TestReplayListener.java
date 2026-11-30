package vigil.workflows;

import org.springframework.context.annotation.Profile;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vigil.engine.api.RunFinished;
import vigil.engine.api.RunMode;
import vigil.tenancy.api.TenantService;

/**
 * The AR-E-10 {@code RunFinished} listener of vigil-workflows for test-mode runs (DM-SM-16; P-36
 * spec Section 6.4 item 4): the running test replay result ends with its path. A result that is no
 * longer running is left as it is, so a second delivery gives the same result (AR-Q-05).
 */
@Component
@Profile("!migrate")
class TestReplayListener {

  private final TenantService tenants;
  private final TestReplays testReplays;

  TestReplayListener(TenantService tenants, TestReplays testReplays) {
    this.tenants = tenants;
    this.testReplays = testReplays;
  }

  @ApplicationModuleListener
  public void on(RunFinished event) {
    if (event.mode() != RunMode.TEST
        || event.testReplayId() == null
        || !tenants.isActive(event.tenantId())) {
      return;
    }
    testReplays.runFinished(event.tenantId(), event.testReplayId(), event.runId());
  }
}
