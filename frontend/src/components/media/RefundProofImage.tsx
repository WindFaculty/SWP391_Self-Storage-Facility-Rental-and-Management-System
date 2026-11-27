import { useEffect, useState } from 'react';
import { apiClient } from '../../api/client';
import { Button } from '../ui/Button';
import { Modal } from '../ui/Modal';

interface RefundProofImageProps {
  url: string;
  alt?: string;
}

/**
 * Displays a protected transfer-receipt image uploaded by the facility manager.
 * Supports both HttpOnly cookie sessions (direct img src) and Bearer-token
 * sessions (authorized fetch to object URL).
 */
export const RefundProofImage = ({
  url,
  alt = 'Ảnh hóa đơn chuyển tiền hoàn trả',
}: RefundProofImageProps) => {
  const token = apiClient.getToken();
  const [blobState, setBlobState] = useState<{ sourceUrl: string; objectUrl: string } | null>(null);
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const [zoomed, setZoomed] = useState(false);

  useEffect(() => {
    if (!token) {
      return;
    }
    let active = true;
    let createdUrl: string | null = null;
    fetch(url, {
      credentials: 'include',
      headers: { Authorization: `Bearer ${token}` },
    })
      .then((res) => {
        if (!res.ok) throw new Error('Failed to load proof');
        return res.blob();
      })
      .then((blob) => {
        createdUrl = URL.createObjectURL(blob);
        if (active) {
          setBlobState({ sourceUrl: url, objectUrl: createdUrl });
        } else {
          URL.revokeObjectURL(createdUrl);
        }
      })
      .catch(() => {
        if (active) {
          setFailedUrl(url);
        }
      });

    return () => {
      active = false;
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [token, url]);

  const resolvedUrl = token
    ? blobState?.sourceUrl === url
      ? blobState.objectUrl
      : null
    : url;
  const failed = failedUrl === url;

  if (failed) {
    return (
      <p className="text-badge text-text-muted">Không tải được ảnh hóa đơn chuyển tiền.</p>
    );
  }

  if (!resolvedUrl) {
    return <div className="h-24 w-36 animate-pulse rounded-md bg-surface-muted" />;
  }

  return (
    <>
      <button
        type="button"
        onClick={() => setZoomed(true)}
        className="group inline-flex flex-col items-start gap-1 text-left"
      >
        <img
          src={resolvedUrl}
          alt={alt}
          onError={() => setFailedUrl(url)}
          className="h-24 w-36 rounded-md border border-border-hairline bg-surface-muted object-cover transition-opacity group-hover:opacity-90"
        />
        <span className="text-badge text-primary group-hover:underline">Xem ảnh lớn</span>
      </button>

      {zoomed ? (
        <Modal
          open
          title="Hóa đơn chuyển tiền hoàn trả"
          onClose={() => setZoomed(false)}
          footer={
            <Button variant="outline" onClick={() => setZoomed(false)}>
              Đóng
            </Button>
          }
        >
          <img
            src={resolvedUrl}
            alt={alt}
            className="max-h-[70vh] w-full rounded-md border border-border-hairline bg-surface-muted object-contain"
          />
        </Modal>
      ) : null}
    </>
  );
};
