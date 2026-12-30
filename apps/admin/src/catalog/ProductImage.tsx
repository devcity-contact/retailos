// The product's image on A-21 (CATL-08): a photo of the pack, uploaded by someone with
// catalog.edit and seen by whoever may read the product. The server checks the file, scales it
// down to fit 1024 pixels and stores it; the product brings a link that works for 5 minutes, so
// the page reads the product again when a link has run out.
import { useTranslation } from "@retailos/i18n";
import { Button, useToast } from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { ImageUp, Trash2 } from "lucide-react";
import { useRef, useState } from "react";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  PRODUCT_IMAGE_MAX_BYTES,
  PRODUCT_IMAGE_TYPES,
  productKeys,
  removeProductImage,
  uploadProductImage,
  type Product,
} from "./api";

export function ImageCard({ product }: { product: Product }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  const input = useRef<HTMLInputElement>(null);
  const reread = useRef<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const [error, show, clear] = useProblem();
  const id = product.id ?? "";
  const image = product.image;

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: productKeys.one(id) });
    await queryClient.invalidateQueries({ queryKey: productKeys.all });
  }

  async function upload(file: File) {
    clear();
    setNote(null);
    if (!PRODUCT_IMAGE_TYPES.includes(file.type)) return setNote(t("admin.products.imageType"));
    if (file.size > PRODUCT_IMAGE_MAX_BYTES) return setNote(t("admin.products.imageSize"));
    setBusy(true);
    try {
      await uploadProductImage(id, file);
      await refresh();
      toast({ title: t("admin.products.imageSaved", { name: product.name }) });
    } catch (failure) {
      show(failure);
    } finally {
      setBusy(false);
      if (input.current) input.current.value = "";
    }
  }

  async function remove() {
    clear();
    setNote(null);
    setBusy(true);
    try {
      await removeProductImage(id);
      await refresh();
      toast({ title: t("admin.products.imageRemoved", { name: product.name }) });
    } catch (failure) {
      show(failure);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card title={t("admin.products.image")}>
      <div className="flex h-48 items-center justify-center overflow-hidden rounded-control border border-dashed border-border bg-subtle p-3">
        {image?.url ? (
          <img
            src={image.url}
            alt={t("admin.products.imageAlt", { name: product.name })}
            className="max-h-full max-w-full object-contain"
            onError={() => {
              // The link lasts 5 minutes: read the product once more for a new one.
              if (reread.current === image.url) return;
              reread.current = image.url ?? null;
              void queryClient.invalidateQueries({ queryKey: productKeys.one(id) });
            }}
          />
        ) : (
          <span className="text-sm text-fg-muted">{t("admin.products.noImage")}</span>
        )}
      </div>
      {mayEdit && (
        <>
          <input
            ref={input}
            type="file"
            accept={PRODUCT_IMAGE_TYPES.join(",")}
            className="sr-only"
            aria-label={t("admin.products.chooseImage")}
            onChange={(event) => {
              const file = event.target.files?.[0];
              if (file) void upload(file);
            }}
          />
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" disabled={busy} onClick={() => input.current?.click()}>
              <ImageUp size={18} aria-hidden />
              {t(image ? "admin.products.replaceImage" : "admin.products.uploadImage")}
            </Button>
            {image && (
              <Button variant="ghost" disabled={busy} onClick={() => void remove()}>
                <Trash2 size={18} aria-hidden />
                {t("admin.products.removeImage")}
              </Button>
            )}
          </div>
          {note && (
            <p role="alert" className="text-sm font-semibold text-error-text">
              {note}
            </p>
          )}
          <Problem error={error} />
          <Note>{t("admin.products.imageHint")}</Note>
        </>
      )}
    </Card>
  );
}
