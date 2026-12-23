import { Button, Group, Text, Anchor, Stack, PinInput } from "@mantine/core";
import { notifications } from "@mantine/notifications";
import { useState } from "react";
import { useNavigate } from "react-router";

import { sessionApi, signIn } from "../../../entities/session";
import { isApiError } from "../../../shared/api";
import { ROUTES } from "../../../shared/config/routes";
import { useCountdown } from "../../../shared/lib/hooks/useCountdown";
import { notifyError } from "../../../shared/lib/notify/notifyError";
import { CODE_LENGTH, confirmCodeValidation } from "../model/validation";

const RESEND_SECONDS = 60; // предположение, уточнить у бэка

interface Props {
  login: string;
  password: string;
  onChangeEmail: () => void;
}

export function ConfirmEmailForm({ login, password, onChangeEmail }: Props) {
  const navigate = useNavigate();
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [resending, setResending] = useState(false);
  const { secondsLeft, restart } = useCountdown(RESEND_SECONDS); // код только что отправлен

  const confirm = async (value: string) => {
    if (loading) return;

    const validationError = confirmCodeValidation(value);
    if (validationError) {
      setError(validationError);
      return;
    }

    setLoading(true);
    setError(null);

    try {
      await sessionApi.confirmRegistration({ login, code: value });
    } catch (e) {
      setLoading(false);
      setCode("");
      if (isApiError(e) && e.status === 429) {
        setError("Слишком много попыток. Подождите и запросите новый код");
      } else if (isApiError(e) && (e.isValidation || e.isNotFound || e.status === 410)) {
        setError("Неверный или просроченный код");
      } else {
        notifyError(e, "Не удалось подтвердить email");
      }
      return;
    }

    try {
      await signIn({ login, password });
    } catch {
      notifications.show({ color: "green", title: "Email подтверждён", message: "Теперь можно войти" });
      navigate(ROUTES.LOGIN, { replace: true });
    } finally {
      setLoading(false);
    }
  };

  const resend = async () => {
    setResending(true);
    try {
      await sessionApi.resendCode(login);
      restart();
      setCode("");
      setError(null);
      notifications.show({ color: "green", message: "Новый код отправлен" });
    } catch (e) {
      if (isApiError(e) && e.status === 429) {
        restart();
        notifications.show({ color: "orange", message: "Код уже отправлен, подождите немного" });
      } else {
        notifyError(e, "Не удалось отправить код");
      }
    } finally {
      setResending(false);
    }
  };

  return (
    <Stack gap="md">
      <Stack gap={8} align="center">
        <PinInput
          length={CODE_LENGTH}
          type="number"
          size="lg"
          placeholder=""
          oneTimeCode
          autoFocus
          value={code}
          error={Boolean(error)}
          disabled={loading}
          aria-label="Код из письма"
          onChange={(value) => {
            setCode(value);
            setError(null);
          }}
          onComplete={confirm}
        />
        <Text size="xs" c="dimmed" ta="center">
          Код действует 15 минут. Если время вышло, то нажмите «Изменить email» и отправьте форму заново.
        </Text>
        {error && (
          <Text size="sm" c="red" ta="center">
            {error}
          </Text>
        )}
      </Stack>

      <Button
        size="lg"
        fullWidth
        loading={loading}
        disabled={code.length < CODE_LENGTH}
        onClick={() => confirm(code)}
      >
        Подтвердить
      </Button>

      <Group justify="center">
        {secondsLeft > 0 ? (
          <Text size="sm" c="dimmed">
            Отправить код ещё раз через {secondsLeft} с
          </Text>
        ) : (
          <Button variant="subtle" size="compact-md" loading={resending} onClick={resend}>
            Отправить код ещё раз
          </Button>
        )}
      </Group>

      <Text ta="center" size="sm" c="dimmed">
        Не тот email?{" "}
        <Anchor component="button" type="button" fw={600} c="dark" onClick={onChangeEmail}>
          Изменить
        </Anchor>
      </Text>
    </Stack>
  );
}