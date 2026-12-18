import { zodResolver } from "@hookform/resolvers/zod";
import { useTranslation } from "@retailos/i18n";
import type { ComponentProps, ReactNode } from "react";
import {
  FormProvider,
  useForm,
  useFormContext,
  type FieldValues,
  type Path,
  type UseFormProps,
  type UseFormReturn,
} from "react-hook-form";
import type { z } from "zod";
import { Button, type ButtonProps } from "./button";
import { cx } from "./cx";
import { formMessageFor, splitFieldErrors, type ServerFieldError } from "./form-errors";
import { TextField, type TextFieldProps } from "./text-field";

/*
 * The forms pattern (WEB-05, ../Doc/ui-design.html): React Hook Form holds the values, a zod schema
 * checks them in the browser with messages in the user's language, and the server's VAL-001 field
 * errors land on the same fields. Other API errors, and a lost connection, show above the buttons;
 * the values are never cleared.
 *
 *   const form = useZodForm(schema, { defaultValues: { name: "" } });
 *   <Form form={form} onSubmit={(values) => api.save(values)}>
 *     <FormTextField name="name" label={t("…")} />
 *     <FormError />
 *     <FormSubmit>{t("…")}</FormSubmit>
 *   </Form>
 */

/** A form whose values `schema` checks. Errors show once a field is left, then on every change. */
export function useZodForm<Schema extends z.ZodType<FieldValues, FieldValues>>(
  schema: Schema,
  options?: Omit<UseFormProps<z.input<Schema>, unknown, z.output<Schema>>, "resolver">,
): UseFormReturn<z.input<Schema>, unknown, z.output<Schema>> {
  const { t } = useTranslation();
  return useForm<z.input<Schema>, unknown, z.output<Schema>>({
    mode: "onTouched",
    ...options,
    resolver: zodResolver(schema, {
      // A message written in the schema wins; otherwise the issue gets our translated text.
      error: (issue) => {
        const { key, values } = formMessageFor(issue);
        return t(key, values);
      },
    }),
  });
}

/** The parts of ApiError (from @retailos/api-client) a form reads, so this package needn't import it. */
interface ProblemLike {
  code: string;
  title: string;
  detail?: string | undefined;
  /** The server's id for the request (X-Request-Id), which support finds the logs and trace by. */
  requestId?: string | undefined;
  errors: readonly ServerFieldError[];
}

function problemOf(error: unknown): ProblemLike | null {
  if (error instanceof Error && "problem" in error) {
    const problem = (error as { problem: unknown }).problem;
    if (problem && typeof problem === "object" && "code" in problem && "title" in problem) {
      return problem as ProblemLike;
    }
  }
  return null;
}

/** The key of the form-level error in React Hook Form's errors. */
const SERVER = "root.server";

/** Where the form-level error keeps the request id, beside its message. */
const REFERENCE = "reference";

/**
 * The request id of an API error (ApiError's `problem.requestId`), to show with its message so the
 * user can quote it to support (OBS-02); undefined for any other error, e.g. a lost connection.
 */
export function errorReference(error: unknown): string | undefined {
  return problemOf(error)?.requestId || undefined;
}

export interface FormProps<Values extends FieldValues, Output> extends Omit<
  ComponentProps<"form">,
  "onSubmit"
> {
  form: UseFormReturn<Values, unknown, Output>;
  /** Saves the checked values. Throw (e.g. ApiError) to show the error on the form. */
  onSubmit: (values: Output) => unknown;
}

export function Form<Values extends FieldValues, Output>({
  form,
  onSubmit,
  className,
  children,
  ...props
}: FormProps<Values, Output>) {
  const { t } = useTranslation();

  const submit = form.handleSubmit(async (values) => {
    try {
      await onSubmit(values);
    } catch (error) {
      const problem = problemOf(error);
      if (!problem) {
        // fetch rejects with a TypeError when the network is down.
        const key = error instanceof TypeError ? "form.networkError" : "form.unexpected";
        form.setError(SERVER, { type: "client", message: t(key) });
        return;
      }
      const { onFields, elsewhere } = splitFieldErrors(problem.errors, form.getValues());
      onFields.forEach(({ path, message }, index) => {
        form.setError(
          path as Path<Values>,
          { type: "server", message },
          { shouldFocus: index === 0 },
        );
      });
      if (onFields.length === 0 || elsewhere.length > 0) {
        const message =
          elsewhere.length > 0
            ? elsewhere.join(" ")
            : [problem.title, problem.detail].filter(Boolean).join(": ");
        // The request id goes with every server error the user sees (OBS-02): it is what they
        // quote to support, who find the request's log lines and trace by it.
        form.setError(SERVER, {
          type: problem.code,
          message,
          ...(problem.requestId ? { types: { [REFERENCE]: problem.requestId } } : {}),
        });
      }
    }
  });

  return (
    <FormProvider {...form}>
      <form
        noValidate
        className={cx("flex flex-col gap-4", className)}
        onSubmit={(event) => void submit(event)}
        {...props}
      >
        {children}
      </form>
    </FormProvider>
  );
}

export interface FormTextFieldProps<Values extends FieldValues> extends Omit<
  TextFieldProps,
  "name" | "error"
> {
  name: Path<Values>;
}

/** A TextField bound to the surrounding Form: its value, and its error from the schema or server. */
export function FormTextField<Values extends FieldValues = FieldValues>({
  name,
  ...props
}: FormTextFieldProps<Values>) {
  const { register, formState, getFieldState } = useFormContext<Values>();
  const { error } = getFieldState(name, formState);
  return <TextField {...props} {...register(name)} error={error?.message} />;
}

/** The form-level error: an API error that isn't about one field, or a lost connection. */
export function FormError({ className }: { className?: string }) {
  const { t } = useTranslation();
  const { formState } = useFormContext();
  const error = formState.errors.root?.["server"];
  if (!error?.message) {
    return null;
  }
  const code = error.type !== "client" ? error.type : undefined;
  // Root errors are typed without `types`, but React Hook Form keeps what setError was given.
  const reference = (error as { types?: Record<string, unknown> }).types?.[REFERENCE];
  return (
    <div
      role="alert"
      className={cx(
        "flex flex-wrap items-baseline gap-x-2 rounded-control bg-error-tint px-4 py-3 text-sm font-semibold text-error-text",
        className,
      )}
    >
      <span>{error.message}</span>
      {code && <span className="font-mono text-xs font-medium">{code}</span>}
      {typeof reference === "string" && (
        <span className="font-mono text-xs font-medium">
          {t("form.reference", { id: reference })}
        </span>
      )}
    </div>
  );
}

/** The submit button: the screen's primary action, disabled while saving. */
export function FormSubmit({ children, ...props }: ButtonProps & { children: ReactNode }) {
  const { formState } = useFormContext();
  return (
    <Button type="submit" variant="primary" disabled={formState.isSubmitting} {...props}>
      {children}
    </Button>
  );
}
