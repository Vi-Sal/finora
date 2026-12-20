import { categoryName, tr } from "../../i18n/core";
import { GlassSheet, GlassTabs } from "../glass/Controls";
import { uploadReceipt } from "./Receipt";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import {
  ArrowDownLeft,
  ArrowUpRight,
  ArrowLeftRight,
  Paperclip,
} from "lucide-react";
import { useData, useSave } from "../../services/api";
import { useUI } from "../../stores/ui";
import { Busy, ErrorBox } from "../glass/System";
import { localToday } from "../../utils/format";
import type { Datum, Preferences } from "../../types";
const schema = z.object({
  amount: z
    .string()
    .regex(/^\d+(\.\d{1,4})?$/)
    .refine((v) => /[1-9]/.test(v)),
  wallet_id: z.string().uuid(),
  transaction_date: z.iso.date(),
});
export function QuickAdd({
  onClose,
  initial = {},
  date,
}: {
  onClose: () => void;
  initial?: Datum;
  date?: string;
}) {
  const wallets = useData<Datum[]>("/wallets"),
    cats = useData<Datum[]>("/categories"),
    prefs = useData<Preferences>("/preferences"),
    save = useSave();
  const [key, setKey] = useState(() => crypto.randomUUID()),
    [error, setError] = useState(""),
    [more, setMore] = useState(false);
  const { register, watch, setValue, handleSubmit, reset } = useForm<
    Record<string, string>
  >({
    defaultValues: {
      type: String(initial.type || "EXPENSE"),
      amount: String(initial.amount ?? ""),
      title: String(initial.title ?? ""),
      transaction_date: String(
        initial.transaction_date || date || localToday(),
      ),
      wallet_id: String(initial.wallet_id || ""),
      category_id: String(initial.category_id || ""),
      destination_wallet_id: String(initial.destination_wallet_id || ""),
      description: String(initial.description || ""),
      fee: String(initial.fee || ""),
      agreed_rate: String(initial.agreed_rate || ""),
      tags: String(initial.tag_names || ""),
    },
  });
  const type = watch("type"),
    wallet = watch("wallet_id"),
    dest = watch("destination_wallet_id"),
    category = watch("category_id"),
    available = (wallets.data || []).filter((w) => !w.archived),
    categories = (cats.data || []).filter(
      (c) => !c.archived && c.type === type,
    );
  const recent = useData<import("../../types").Page>(
    "/transactions?size=10&status=POSTED&type=" + type,
    type === "EXPENSE" || type === "INCOME",
  );
  const recentIds = [
    ...new Set((recent.data?.items || []).map((t) => t.category_id)),
  ];
  const shortcuts = [
    ...categories.filter((c) => c.favorite),
    ...recentIds
      .map((id) => categories.find((c) => c.id === id))
      .filter((c): c is Datum => !!c),
  ]
    .filter((c, i, a) => a.findIndex((x) => x.id === c.id) === i)
    .slice(0, 4);
  const source = available.find((w) => w.id === wallet),
    target = available.find((w) => w.id === dest),
    transfer = type === "TRANSFER",
    isRefund = type === "REFUND";
  useEffect(() => {
    if (!wallet && wallets.data && prefs.data)
      setValue(
        "wallet_id",
        String(prefs.data.default_wallet || available[0]?.id || ""),
      );
  }, [wallet, wallets.data, prefs.data, setValue]);
  useEffect(() => {
    if (
      !transfer &&
      !isRefund &&
      categories.length &&
      !categories.some((c) => c.id === category)
    )
      setValue("category_id", String(categories[0].id));
  }, [type, cats.data, category, transfer, isRefund, setValue]);
  const cfg = useData<{ enabled: boolean }>("/receipts/config"),
    [file, setFile] = useState<File | null>(null);
  const submit = handleSubmit(async (v, event) => {
    setError("");
    if (!schema.safeParse(v).success) {
      setError("Enter a positive amount, an active wallet, and a valid date.");
      return;
    }
    const another =
      (event?.nativeEvent as SubmitEvent)?.submitter?.getAttribute("value") ===
      "another";
    const title =
      v.title.trim() ||
      String(
        categories.find((c) => c.id === v.category_id)?.name ||
          (transfer ? "Wallet transfer" : "Refund"),
      );
    try {
      const result = await save.mutateAsync({
        path: initial.id ? "/transactions/" + initial.id : "/transactions",
        method: initial.id ? "PUT" : "POST",
        key,
        body: {
          type,
          title,
          amount: v.amount,
          wallet_id: v.wallet_id,
          transaction_date: v.transaction_date,
          category_id: transfer || isRefund ? null : v.category_id,
          destination_wallet_id: transfer ? v.destination_wallet_id : null,
          agreed_rate:
            transfer && source?.currency !== target?.currency
              ? v.agreed_rate
              : null,
          fee: transfer ? v.fee || "0" : null,
          description: v.description,
          tags: v.tags
            ?.split(",")
            .map((t) => t.trim())
            .filter(Boolean),
          parent_id: isRefund ? initial.parent_id : null,
        },
      });
      if (file) {
        try {
          await uploadReceipt((result as { id: string }).id, file);
          setFile(null);
        } catch (e) {
          useUI
            .getState()
            .notify(
              "Transaction saved. " +
                (e as Error).message +
                " Retry from transaction details.",
            );
          onClose();
          return;
        }
      }
      useUI
        .getState()
        .notify(initial.id ? "Changes saved" : "Transaction saved");
      if (another) {
        reset({ ...v, amount: "", title: "", description: "", tags: "" });
        setKey(crypto.randomUUID());
      } else onClose();
    } catch (e) {
      setError((e as Error).message);
    }
  });
  return (
    <GlassSheet
      title={
        initial.id
          ? tr("Edit transaction")
          : isRefund
            ? tr("Record refund")
            : tr("Add transaction")
      }
      onClose={onClose}
    >
      {wallets.isLoading || cats.isLoading ? (
        <Busy />
      ) : wallets.error || cats.error ? (
        <ErrorBox error={wallets.error || cats.error} />
      ) : !available.length ? (
        <p>{tr("Create an active wallet in Wallets first.")}</p>
      ) : (
        <form className="form" onSubmit={submit}>
          {!isRefund && (
            <GlassTabs>
              {(
                [
                  ["EXPENSE", ArrowUpRight],
                  ["INCOME", ArrowDownLeft],
                  ["TRANSFER", ArrowLeftRight],
                ] as const
              ).map(([v, I]) => (
                <button
                  type="button"
                  className={type === v ? "selected" : ""}
                  key={v}
                  onClick={() => setValue("type", v)}
                >
                  <I size={15} />
                  {tr(v[0] + v.slice(1).toLowerCase())}
                </button>
              ))}
            </GlassTabs>
          )}
          <label className="amount-field">
            {tr("Amount")}{" "}
            <div>
              <span>{source?.currency === "KHR" ? "៛" : "$"}</span>
              <input
                aria-label={tr("Amount")}
                autoFocus
                inputMode="decimal"
                placeholder="0.00"
                autoComplete="off"
                {...register("amount")}
                required
              />
            </div>
          </label>
          {!isRefund && (
            <label>
              {tr("Currency")}
              <select
                value={String(
                  source?.currency || prefs.data?.currency || "USD",
                )}
                onChange={(e) => {
                  const found = available.find(
                    (w) => w.currency === e.target.value,
                  );
                  if (found) setValue("wallet_id", String(found.id));
                }}
              >
                {["USD", "KHR"].map((c) => (
                  <option
                    key={c}
                    disabled={!available.some((w) => w.currency === c)}
                  >
                    {c}
                  </option>
                ))}
              </select>
            </label>
          )}
          <div className="pair">
            <label>
              {tr("Wallet")}
              <select {...register("wallet_id")} required>
                {available.map((w) => (
                  <option key={String(w.id)} value={String(w.id)}>
                    {w.name} · {w.currency}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {tr("Date")}
              <input
                type="date"
                max={localToday(prefs.data?.timezone)}
                {...register("transaction_date")}
                required
              />
            </label>
          </div>
          {transfer ? (
            <>
              <label>
                {tr("Destination wallet")}
                <select required {...register("destination_wallet_id")}>
                  <option value="">{tr("Choose a wallet")}</option>
                  {available
                    .filter((w) => w.id !== wallet)
                    .map((w) => (
                      <option value={String(w.id)} key={String(w.id)}>
                        {w.name} · {w.currency}
                      </option>
                    ))}
                </select>
              </label>
              {target && source?.currency !== target.currency && (
                <label>
                  {tr("Agreed rate (")}{target.currency} {tr("per")} {source?.currency})
                  <input
                    required
                    inputMode="decimal"
                    {...register("agreed_rate")}
                  />
                </label>
              )}
              <label>
                {tr("Transfer fee (")}{source?.currency})
                <input
                  type="number"
                  min="0"
                  step=".0001"
                  {...register("fee")}
                />
              </label>
            </>
          ) : (
            !isRefund && (
              <label>
                {tr("Category")}
                <select required {...register("category_id")}>
                  {categories.map((c) => (
                    <option key={String(c.id)} value={String(c.id)}>
                      {c.favorite ? "★ " : ""}
                      {categoryName(String(c.name), c.builtin_category)}
                    </option>
                  ))}
                </select>
              </label>
            )
          )}
          {!transfer && !isRefund && shortcuts.length > 0 && (
            <div className="actions wrap">
              {shortcuts.map((c) => (
                <button
                  className="secondary"
                  type="button"
                  key={String(c.id)}
                  aria-pressed={category === c.id}
                  onClick={() => setValue("category_id", String(c.id))}
                >
                  {categoryName(String(c.name), c.builtin_category)}
                </button>
              ))}
            </div>
          )}
          <label>
            {tr("Title")}
            <input
              placeholder={transfer ? tr("Wallet transfer") : tr("Use category name")}
              maxLength={160}
              {...register("title")}
            />
          </label>
          <button
            type="button"
            className="text-button"
            onClick={() => setMore(!more)}
          >
            {more ? tr("Hide details") : tr("Add notes and tags")}
          </button>
          {more && (
            <>
              <label>
                {tr("Notes")}
                <textarea {...register("description")} />
              </label>
              <label>
                {tr("Tags")}
                <input
                  placeholder={tr("Separate with commas")}
                  {...register("tags")}
                />
              </label>
              {cfg.data?.enabled ? (
                <label>
                  {tr("Receipt (up to 5 MiB)")}
                  <input
                    type="file"
                    accept="image/jpeg,image/png,image/webp,application/pdf"
                    onChange={(e) => setFile(e.target.files?.[0] || null)}
                  />
                </label>
              ) : (
                <small>
                  <Paperclip size={14} /> {tr("Receipt storage is unavailable.")}
                </small>
              )}
            </>
          )}
          {error && (
            <p className="error" role="alert">
              {tr(error)}
            </p>
          )}
          <div className="actions">
            <button className="primary" disabled={save.isPending}>
              {save.isPending
                ? tr("Saving…")
                : initial.id
                  ? tr("Save changes")
                  : tr("Save transaction")}
            </button>
            {!initial.id && (
              <button
                className="secondary"
                value="another"
                disabled={save.isPending}
              >
                {tr("Save & add another")}
              </button>
            )}
          </div>
        </form>
      )}
    </GlassSheet>
  );
}
