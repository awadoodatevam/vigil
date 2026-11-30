package vigil.setup.api;

import java.util.List;
import java.util.UUID;
import vigil.shared.TenantId;

/** The setup screen's requests to vigil-setup (PM-M22). */
public interface SetupService {

  /**
   * DM-E-81, PM-M22-02: the readiness gaps, derived on every call from the current service map, the
   * active teams and the active sources, by gap type, then name, then key.
   */
  List<ReadinessGap> readinessGaps(TenantId tenantId);

  /**
   * DC-S07-02, DM-C-07: changes the address of the active source's connector instance for the user,
   * with one {@code configuration_changed} event, in one transaction; an unchanged address writes
   * nothing. Returns the saved address. Refusals: {@code FORBIDDEN} without {@code manage_setup},
   * {@code NOT_FOUND} for a key that is not an active source, {@code INVALID} with {@link
   * #ADDRESS_MESSAGE}.
   */
  String changeSourceAddress(TenantId tenantId, UUID userId, String sourceKey, String address);

  /** The refusal of an address that is not an http or https address (DC-S07-02). */
  String ADDRESS_MESSAGE = "Address: must be an http or https address of at most 500 characters.";
}
