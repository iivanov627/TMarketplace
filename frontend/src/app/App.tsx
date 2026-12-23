import { MantineProvider } from "@mantine/core";
import { BrowserRouter } from "react-router";
import "@mantine/core/styles.css";
import "@mantine/notifications/styles.css";
import { AppRouter } from "./router";
import { cssVariablesResolver, theme } from "../shared/config/theme";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Notifications } from "@mantine/notifications";
import { ErrorBoundary } from "../shared/ui/ErrorBoundary";
import { ApiError, configureApiClient } from "../shared/api";
import { sessionApi, sessionStore } from "../entities/session";

const withRefreshLock = <T,>(task: () => Promise<T>): Promise<T> =>
  "locks" in navigator
    ? navigator.locks.request("marketplace.refresh", task)
    : task();

configureApiClient({
  getAccessToken: () => sessionStore.getState().accessToken,
  refreshAccessToken: () => {
    const usedRefresh = sessionStore.getState().refreshToken;
    if (!usedRefresh) return Promise.resolve(null);

    return withRefreshLock(async () => {
      sessionStore.reload();
      const current = sessionStore.getState();
      if (!current.refreshToken) return null;
      if (current.refreshToken !== usedRefresh) return current.accessToken;

      let tokens;
      try {
        tokens = await sessionApi.refresh(current.refreshToken);
      } catch (error) {
        if (error instanceof ApiError && [400, 401, 403].includes(error.status ?? 0)) {
          return null;
        }
        throw error;
      }

      sessionStore.setTokens(tokens.accessToken, tokens.refreshToken);
      return tokens.accessToken;
    });
  },
  onUnauthorized: () => sessionStore.clear(),
});


const queryClient = new QueryClient();

export function App() {
  return (
    <MantineProvider theme={theme} cssVariablesResolver={cssVariablesResolver}>
      <Notifications position="top-center" />
      <QueryClientProvider client={queryClient}>
        <BrowserRouter>
          <ErrorBoundary>
            <AppRouter />
          </ErrorBoundary>
        </BrowserRouter>
      </QueryClientProvider>
    </MantineProvider>
  );
}
