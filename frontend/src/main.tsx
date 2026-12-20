import React, { Suspense } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter } from "react-router-dom";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MotionConfig } from "motion/react";
import { Busy, Feedback } from "./components/glass/System";
import App from "./app/App";
import "@fontsource-variable/plus-jakarta-sans";
import "./styles/app.css";
import "./styles/themes.css";
import "@fontsource-variable/noto-sans-khmer";
import "./i18n/language.css";
const client = new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
      staleTime: 20000,
      // No refetch on every tab switch: changes are pushed over the live WebSocket
      // (services/live.ts), which also catches up once after a dropped connection.
      refetchOnWindowFocus: false,
      refetchOnReconnect: true,
    },
    mutations: { retry: false },
  },
});
createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <MotionConfig reducedMotion="user">
      <QueryClientProvider client={client}>
        <BrowserRouter>
          <Feedback />
          <Suspense fallback={<Busy />}>
            <App />
          </Suspense>
        </BrowserRouter>
      </QueryClientProvider>
    </MotionConfig>
  </React.StrictMode>,
);
if (import.meta.env.PROD && "serviceWorker" in navigator)
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
  });
