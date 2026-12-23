import { Button, PasswordInput, Stack, TextInput } from "@mantine/core";
import { useForm } from "@mantine/form";
import { useState } from "react";

import { sessionApi } from "../../../entities/session";
import { isApiError } from "../../../shared/api";
import { notifyError } from "../../../shared/lib/notify/notifyError";
import { registerValidation } from "../model/validation";

interface Props {
  defaultLogin?: string;
  onRegistered: (login: string, password: string) => void;
}

export function RegisterForm({ defaultLogin = "", onRegistered }: Props) {
  const [loading, setLoading] = useState(false);

  const form = useForm({
    initialValues: { login: defaultLogin, password: "", passwordConfirm: "" },
    validate: registerValidation,
  });

  const handleSubmit = form.onSubmit(async (values) => {
    setLoading(true);
    const login = values.login.trim();

    try {
      await sessionApi.register({ login, password: values.password });
      onRegistered(login, values.password); // дальше страница покажет ввод кода
    } catch (error) {
      if (isApiError(error) && error.fieldErrors) {
        form.setErrors(error.fieldErrors);
      } else if (isApiError(error) && error.isConflict) {
        form.setFieldError("login", "Этот email уже зарегистрирован");
      } else {
        notifyError(error, "Не удалось зарегистрироваться");
      }
    } finally {
      setLoading(false);
    }
  });

  return (
    <form onSubmit={handleSubmit} noValidate>
      <Stack gap="md">
        <TextInput
          label="Email"
          placeholder="Введите email"
          type="email"
          inputMode="email"
          autoComplete="email"
          {...form.getInputProps("login")}
        />
        <PasswordInput
          label="Пароль"
          placeholder="Введите пароль"
          autoComplete="new-password"
          description="Минимум 8 символов: заглавная и строчная латинские буквы, цифра и спецсимвол"
          {...form.getInputProps("password")}
        />
        <PasswordInput
          label="Повторите пароль"
          placeholder="Введите пароль"
          autoComplete="new-password"
          {...form.getInputProps("passwordConfirm")}
        />
        <Button 
          type="submit" 
          size="lg" 
          fullWidth
           loading={loading}>
          Зарегистрироваться
        </Button>
      </Stack>
    </form>
  );
}