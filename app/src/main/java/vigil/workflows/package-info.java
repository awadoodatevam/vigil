@ApplicationModule(
    allowedDependencies = {
      "shared",
      "tenancy :: api",
      "engine :: api",
      "incidents :: api",
      "routing :: api",
      "identity :: api",
      "diagnostics :: api",
      "audit :: api",
      "servicemap :: api",
      "intake :: api"
    })
package vigil.workflows;

import org.springframework.modulith.ApplicationModule;
