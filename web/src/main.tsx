import "@fontsource-variable/inter";
import "@fontsource-variable/jetbrains-mono";
import "./app/tokens.css";
import { QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, RouterProvider } from "react-router";
import App from "./app/App";
import { createQueryClient } from "./app/queryClient";

// A data router, for the workflow editor's leave warning (React Router's blocker, P-37 spec Section 6.7 item 2); the
// application's own routes are matched inside App.
const router = createBrowserRouter([{ path: "*", element: <App /> }]);

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <QueryClientProvider client={createQueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
