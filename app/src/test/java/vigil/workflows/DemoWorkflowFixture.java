package vigil.workflows;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import vigil.identity.api.IdentityService;
import vigil.setup.api.Installation;
import vigil.setup.api.SeedImportState;
import vigil.setup.api.SeedImportView;
import vigil.setup.api.SeedImports;
import vigil.shared.Key;
import vigil.shared.TenantId;
import vigil.testsupport.SeedBundles;
import vigil.testsupport.TestEmbedding;
import vigil.testsupport.TestSecrets;
import vigil.testsupport.TestTenants;
import vigil.testsupport.VigilDatabase;
import vigil.testsupport.VigilTestApp;
import vigil.workflows.api.WorkflowService;

/**
 * The fixture of P-35's workflow tests: vigil-app with a tenant seeded from the demo bundle of
 * {@code docs/31-demo-data} (its five users, teams, diagnostics, service map and workflow version
 * 1), reached on {@code host}.
 */
public final class DemoWorkflowFixture implements AutoCloseable {

  /** The five users of DD-F-01. */
  public static final List<String> USERS =
      List.of("presenter", "noc-l1", "dbops-engineer", "dbops-lead", "admin");

  public final VigilTestApp app;
  public final TestSecrets secrets;
  public final JdbcClient postgres;
  public final WorkflowService workflows;
  public final String host;
  private final IdentityService identity;
  private int tenants;

  public DemoWorkflowFixture(String host) {
    this(host, new Class<?>[0]);
  }

  /** As the other constructor, with the bean classes added to the application. */
  public DemoWorkflowFixture(String host, Class<?>... beans) {
    this(host, Map.of(), beans);
  }

  /** As the other constructors, with {@code moreSecrets} in the secrets folder (P-38). */
  public DemoWorkflowFixture(String host, Map<String, String> moreSecrets, Class<?>... beans) {
    this.host = host;
    VigilDatabase database = VigilDatabase.fresh();
    Map<String, String> values = new LinkedHashMap<>(moreSecrets);
    values.put("installation-token", TestSecrets.randomToken());
    USERS.forEach(user -> values.put("seed-password-" + user, TestTenants.randomPassword()));
    secrets = TestSecrets.create(database, values);
    app = VigilTestApp.start(database, secrets.folder(), List.of(), beans);
    app.awaitStarted();
    postgres = database.postgres();
    workflows = app.context().getBean(WorkflowService.class);
    identity = app.context().getBean(IdentityService.class);
  }

  /** A new tenant seeded from the demo bundle; the first one is reached on {@code host}. */
  public TenantId tenant() {
    SeedImports seedImports = app.context().getBean(SeedImports.class);
    Installation installation = app.context().getBean(Installation.class);
    TenantId tenant = installation.createTenant("workflow-" + ++tenants);
    UUID id = seedImports.start(tenant, demoBundle()).id();
    long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    SeedImportView view = seedImports.seedImport(id).orElseThrow();
    while (view.state() == SeedImportState.RUNNING) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("the seed import is still running after 60 s");
      }
      try {
        Thread.sleep(100);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
      view = seedImports.seedImport(id).orElseThrow();
    }
    if (view.state() != SeedImportState.SUCCEEDED) {
      throw new AssertionError("the seed import ended " + view.state());
    }
    if (tenants == 1) {
      installation.setAlias(host, tenant);
    }
    return tenant;
  }

  private static byte[] demoBundle() {
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    Map<String, String> values =
        SeedBundles.testValues("SHA256:" + Base64.getEncoder().encodeToString(key));
    values.put("endpoint.local_embedding", TestEmbedding.shared().address());
    return SeedBundles.demoBundle(values);
  }

  public UUID userId(TenantId tenant, String username) {
    return identity.userByUsername(tenant, new Key(username)).orElseThrow().id();
  }

  public String password(String username) {
    return secrets.value("seed-password-" + username);
  }

  /** The number of audit events of the tenant. */
  public long auditEvents(TenantId tenant) {
    return postgres
        .sql("SELECT count(*) FROM audit.audit_event WHERE tenant_id = :t")
        .param("t", tenant.value())
        .query(Long.class)
        .single();
  }

  /** The number of event publications of this event type that name {@code text}. */
  public long publications(String eventType, String text) {
    return postgres
        .sql(
            "SELECT count(*) FROM platform.event_publication WHERE event_type = :type"
                + " AND serialized_event LIKE :text")
        .param("type", eventType)
        .param("text", "%" + text + "%")
        .query(Long.class)
        .single();
  }

  @Override
  public void close() {
    app.close();
  }
}
