import { QueryClient } from "@tanstack/react-query";
import { renderToStaticMarkup } from "react-dom/server";
import { afterEach, describe, expect, it, vi } from "vitest";
import { buttons } from "../test/markup";
import { textOf } from "../test/render";
import {
  POLLED_KEYS,
  SETUP_POLL_MS,
  gapsQuery,
  serviceMapQuery,
  sourcesQuery,
} from "./queries";
import {
  SAVED_FOR_MS,
  rereadAfterImport,
  rereadSources,
  showSaved,
} from "./SetupPage";
import styles from "./setup.module.css";
import { IDLE, SetupView, type SetupViewProps } from "./SetupView";
import {
  gapText,
  type ReadinessGap,
  type ServiceMapGeneration,
  type SetupSource,
} from "./texts";

const NOW = Date.parse("2026-10-10T12:00:00.000Z");

function source(over: Partial<SetupSource>): SetupSource {
  return {
    source_key: "zabbix-lab",
    name: "Zabbix — Jazz lab",
    source_kind: "zabbix",
    address: "http://lab-zabbix-web:8080",
    health: "healthy",
    last_contact_at: "2026-10-10T11:59:48.000Z",
    last_test_at: "2026-10-10T11:59:48.000Z",
    last_test_outcome: "passed",
    last_test_reason: null,
    stale_after_s: 120,
    disconnected_after_s: 300,
    health_check_interval_s: 30,
    ...over,
  };
}

const ALERTMANAGER = source({
  source_key: "alertmanager-lab",
  name: "Alertmanager — Jazz lab",
  source_kind: "alertmanager",
  address: "http://lab-alertmanager:9094",
  health: "disconnected",
  last_contact_at: "2026-10-10T11:56:30.000Z",
  last_test_at: "2026-10-10T11:59:58.000Z",
  last_test_outcome: "failed",
  last_test_reason: "Could not connect to lab-alertmanager:9094.",
});

const GENERATION: ServiceMapGeneration = {
  generation: 2,
  file_name: "02-service-map.yaml",
  imported_by: {
    kind: "user",
    user_id: "u",
    display_name: "Platform Administrator",
  },
  imported_at: "2026-10-10T11:58:00.000Z",
  counts: { services: 4, components: 12, identity_keys: 15, dependencies: 6 },
};

const GAPS: ReadinessGap[] = [
  {
    gap_type: "server_without_owner",
    key: "srv-rpt-01",
    name: "Reporting server",
  },
  {
    gap_type: "service_without_criticality",
    key: "svc-mgmt-reports",
    name: "Management Reports",
  },
  {
    gap_type: "source_not_healthy",
    key: "alertmanager-lab",
    name: "Alertmanager — Jazz lab",
  },
];

function render(over: Partial<SetupViewProps> = {}): string {
  return renderToStaticMarkup(
    <SetupView
      sources={{
        data: [ALERTMANAGER, source({})],
        failure: null,
        onTryAgain: () => {},
      }}
      serviceMap={{ data: GENERATION, failure: null, onTryAgain: () => {} }}
      gaps={{ data: GAPS, failure: null, onTryAgain: () => {} }}
      product="Techfinity"
      canManage
      controls={{}}
      onTest={() => {}}
      onEdit={() => {}}
      onAddressText={() => {}}
      onSave={() => {}}
      onCancel={() => {}}
      importState={{
        chosen: false,
        importing: false,
        notice: null,
        failure: null,
        inputKey: 0,
      }}
      onChoose={() => {}}
      onImport={() => {}}
      now={NOW}
      zone="UTC"
      {...over}
    />,
  );
}

/** The text blocks (p) of each source card, spans joined as the browser shows them. */
function cards(html: string): string[][] {
  return html
    .split('data-testid="source-card"')
    .slice(1)
    .map((card) =>
      [...card.matchAll(/<p\b[^>]*>([\s\S]*?)<\/p>/g)].map((block) =>
        textOf(block[1]),
      ),
    );
}

afterEach(() => {
  vi.useRealTimers();
});

describe("setup screen", () => {
  it("DC-S07-02 the card lines for each health and last test, the ages and the thresholds", () => {
    const [alertmanager, zabbix] = cards(render());
    expect(alertmanager).toEqual([
      "Alertmanager — Jazz lab Alertmanager",
      "Address: http://lab-alertmanager:9094",
      "Health: Disconnected last contact 3 min 30 s ago",
      "Last test: Failed, 11:59:58: Could not connect to lab-alertmanager:9094.",
      "Stale after 2 min without contact. Disconnected after 5 min without contact or after a failed test. Tested every 30 s.",
    ]);
    expect(zabbix.slice(1, 4)).toEqual([
      "Address: http://lab-zabbix-web:8080",
      "Health: Healthy last contact 12 s ago",
      "Last test: Passed, 11:59:48",
    ]);
    const fresh = cards(
      render({
        sources: {
          data: [
            source({
              health: "stale",
              last_contact_at: null,
              last_test_at: null,
              last_test_outcome: null,
            }),
          ],
          failure: null,
          onTryAgain: () => {},
        },
      }),
    )[0];
    expect(fresh.slice(2, 4)).toEqual([
      "Health: Stale no contact yet",
      "Not tested yet",
    ]);
    const html = render();
    expect(html).toContain(
      `<span class="${styles.notHealthy}" data-health="disconnected">Disconnected</span>`,
    );
    expect(html).toContain(
      `<span class="${styles.healthy}" data-health="healthy">Healthy</span>`,
    );
    const editing = render({
      controls: {
        "alertmanager-lab": {
          ...IDLE,
          editing: "ftp://x",
          refusal:
            "Address: must be an http or https address of at most 500 characters.",
        },
        "zabbix-lab": { ...IDLE, testing: true },
      },
    });
    const [first, second] = editing.split('data-testid="source-card"').slice(1);
    expect(textOf(first)).toContain(
      "AlertmanagerAddressAddress: must be an http or https address of at most 500 characters.SaveCancelHealth:",
    );
    expect(first).toContain('value="ftp://x"');
    expect(textOf(second)).toContain("Test connectionTesting…Edit address");
    expect(second).toMatch(/<button[^>]*disabled=""[^>]*>Test connection</);
    const failed = render({
      controls: {
        "zabbix-lab": {
          ...IDLE,
          testFailure: "Could not test connection. No connection.",
        },
      },
    });
    expect(textOf(failed)).toContain(
      "Test connectionCould not test connection. No connection.Edit address",
    );
  });

  it("DC-S07-03 the generation line, the success notice and the refusal lines", () => {
    const part = (html: string) =>
      textOf(html.split('data-testid="service-map"')[1].split("</section>")[0]);
    expect(part(render())).toBe(
      ">Current service map: generation 2, 02-service-map.yaml, imported by Platform Administrator at 11:58:00: 4 services, 12 components, 15 identity keys, 6 dependencies.Import service map fileImportAn import replaces the service map used for new alerts. Incidents keep the components their alerts were matched to.",
    );
    const seeded = render({
      serviceMap: {
        data: {
          ...GENERATION,
          generation: 1,
          imported_by: { kind: "module", user_id: null, display_name: null },
          counts: {
            services: 1,
            components: 1,
            identity_keys: 1,
            dependencies: 1,
          },
        },
        failure: null,
        onTryAgain: () => {},
      },
    });
    expect(part(seeded)).toContain(
      "generation 1, 02-service-map.yaml, imported by Techfinity (automatic) at 11:58:00: 1 service, 1 component, 1 identity key, 1 dependency.",
    );
    const imported = render({
      importState: {
        chosen: false,
        importing: false,
        notice: {
          kind: "success",
          text: "Imported generation 2: 4 services, 12 components, 15 identity keys, 6 dependencies.",
        },
        failure: null,
        inputKey: 1,
      },
    });
    expect(part(imported)).toContain(
      "matched to.Imported generation 2: 4 services, 12 components, 15 identity keys, 6 dependencies.",
    );
    const refused = (problems: string[]) =>
      render({
        importState: {
          chosen: true,
          importing: false,
          notice: { kind: "refusal", problems },
          failure: null,
          inputKey: 0,
        },
      });
    expect(
      part(
        refused(["services: key 'svc-balance-check' appears more than once."]),
      ),
    ).toContain(
      "matched to.The file was not imported. 1 problem:services: key 'svc-balance-check' appears more than once.",
    );
    const two = refused(["a.", "b."]);
    expect(part(two)).toContain("The file was not imported. 2 problems:a.b.");
    expect(two).toContain(
      `<ul class="${styles.problems}"><li>a.</li><li>b.</li></ul>`,
    );
    expect(render()).toMatch(/<button[^>]*disabled=""[^>]*>Import</);
    expect(
      render({
        importState: {
          chosen: true,
          importing: false,
          notice: null,
          failure: "Could not import. The request is too large.",
          inputKey: 0,
        },
      }),
    ).toMatch(
      />Import<\/button><p[^>]*>Could not import\. The request is too large\.</,
    );
    expect(
      part(
        render({
          serviceMap: { data: null, failure: null, onTryAgain: () => {} },
        }),
      ),
    ).toMatch(/^>Import service map file/);
  });

  it("DC-S07-04 the gap lines and No readiness gaps.", () => {
    const gaps = (html: string) =>
      [
        ...html
          .split('data-testid="readiness-gaps"')[1]
          .matchAll(/<li>([^<]*)<\/li>/g),
      ].map((m) => textOf(m[1]));
    expect(gaps(render())).toEqual([
      "Reporting server (srv-rpt-01): server with no owner",
      "Management Reports (svc-mgmt-reports): service with no criticality",
      "Alertmanager — Jazz lab: source not healthy",
    ]);
    const none = render({
      gaps: { data: [], failure: null, onTryAgain: () => {} },
    });
    expect(textOf(none.split('data-testid="readiness-gaps"')[1])).toBe(
      ">No readiness gaps.",
    );
  });

  it("DC-TX-11 the readiness gap texts", () => {
    expect(GAPS.map(gapText)).toEqual([
      "Reporting server (srv-rpt-01): server with no owner",
      "Management Reports (svc-mgmt-reports): service with no criticality",
      "Alertmanager — Jazz lab: source not healthy",
    ]);
  });

  it("DC-S07-01 the sections in order and the controls only with manage_setup", () => {
    const html = render();
    expect(
      [...html.matchAll(/<h[12][^>]*>([^<]*)</g)].map((m) => m[1]),
    ).toEqual(["Setup", "Monitoring sources", "Service map", "Readiness gaps"]);
    expect(buttons(html)).toEqual([
      "Test connection",
      "Edit address",
      "Test connection",
      "Edit address",
      "Import",
    ]);
    const viewer = render({ canManage: false });
    expect(buttons(viewer)).toEqual([]);
    expect(viewer).not.toContain('type="file"');
    expect(textOf(viewer)).toContain("6 dependencies.An import replaces");
    const states = render({
      sources: { data: undefined, failure: null, onTryAgain: () => {} },
      serviceMap: {
        data: undefined,
        failure: "No connection.",
        onTryAgain: () => {},
      },
    });
    expect(textOf(states)).toContain(
      "Monitoring sourcesLoading…Service mapCould not load this part. No connection.Try againReadiness gaps",
    );
  });

  it("DC-U-16 Saved. for 5 s", () => {
    expect(SAVED_FOR_MS).toBe(5_000);
    vi.useFakeTimers();
    const changes: [string, boolean | undefined][] = [];
    const timers = new Map<string, ReturnType<typeof setTimeout>>();
    showSaved(
      "zabbix-lab",
      (key, change) => changes.push([key, change.saved]),
      timers,
    );
    expect(changes).toEqual([["zabbix-lab", true]]);
    vi.advanceTimersByTime(4_999);
    expect(changes).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(changes).toEqual([
      ["zabbix-lab", true],
      ["zabbix-lab", false],
    ]);
    expect(
      textOf(render({ controls: { "zabbix-lab": { ...IDLE, saved: true } } })),
    ).toContain("Edit addressSaved.");
  });

  it("AR-I-05 the sources and the gaps are read every 3 s, the service map only on opening and after an import", async () => {
    expect(SETUP_POLL_MS).toBe(3_000);
    expect(sourcesQuery.refetchInterval).toBe(3_000);
    expect(gapsQuery.refetchInterval).toBe(3_000);
    expect(sourcesQuery.refetchIntervalInBackground).toBe(true);
    expect(serviceMapQuery.refetchInterval).toBeUndefined();
    expect(POLLED_KEYS).toEqual([["setup-sources"], ["setup-readiness-gaps"]]);
    const client = new QueryClient();
    const refetched: unknown[] = [];
    vi.spyOn(client, "refetchQueries").mockImplementation((filters) => {
      refetched.push(filters?.queryKey);
      return Promise.resolve();
    });
    await rereadAfterImport(client);
    expect(refetched).toEqual([
      ["setup-service-map"],
      ["setup-readiness-gaps"],
    ]);
    refetched.length = 0;
    await rereadSources(client);
    expect(refetched).toEqual([["setup-sources"], ["setup-readiness-gaps"]]);
  });

  it("VD-C-44 the gap lines", () => {
    const part = render().split('data-testid="readiness-gaps"')[1];
    expect(part).toMatch(new RegExp(`^><ul class="${styles.gaps}"><li>`));
    const none = render({
      gaps: { data: [], failure: null, onTryAgain: () => {} },
    });
    expect(none).toContain(
      `<p class="${styles.noGaps}">No readiness gaps.</p>`,
    );
  });
});
