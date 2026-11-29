import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { from, map, switchMap } from 'rxjs';
import { environment } from '../environments/environment.prod';

async function decryptAesGcm(ivBase64: string, cipherBase64: string, keyBase64: string): Promise<any> {
  const keyBytes = Uint8Array.from(atob(keyBase64.trim()), (c) => c.charCodeAt(0));
  const ivBytes = Uint8Array.from(atob(ivBase64.trim()), (c) => c.charCodeAt(0));
  const cipherBytes = Uint8Array.from(atob(cipherBase64.trim()), (c) => c.charCodeAt(0));

  const cryptoKey = await crypto.subtle.importKey(
    'raw',
    keyBytes,
    { name: 'AES-GCM' },
    false,
    ['decrypt']
  );

  const plainBuffer = await crypto.subtle.decrypt(
    { name: 'AES-GCM', iv: ivBytes, tagLength: 128 },
    cryptoKey,
    cipherBytes
  );

  return JSON.parse(new TextDecoder().decode(plainBuffer));
}

export const RequestInterceptor: HttpInterceptorFn = (req, next) => {
  let modifiedReq = req;
  const headersToSet: Record<string, string> = {};

  if (req.url.includes('/history') && !req.headers.has('X-Verified-Mobile')) {
    const mobile = localStorage.getItem('userMobile');
    if (mobile && mobile.trim()) {
      headersToSet['X-Verified-Mobile'] = mobile.trim();
    }
  }

  if (req.url.includes('/admin/') && !req.headers.has('X-Admin-Key')) {
    const adminToken = sessionStorage.getItem('admin_token');
    if (adminToken && adminToken.trim()) {
      headersToSet['X-Admin-Key'] = adminToken.trim();
    }
  }

  if (Object.keys(headersToSet).length > 0) {
    modifiedReq = req.clone({ setHeaders: headersToSet });
  }

  const keyBase64 = (environment as any).apiEncryptionKey as string | undefined;

  return next(modifiedReq).pipe(
    switchMap((event) => {
      if (
        keyBase64 &&
        event instanceof HttpResponse &&
        event.body &&
        typeof event.body === 'object' &&
        (event.body as any).encrypted === true &&
        (event.body as any).iv &&
        (event.body as any).data
      ) {
        const body = event.body as { iv: string; data: string };
        return from(decryptAesGcm(body.iv, body.data, keyBase64)).pipe(
          map((decryptedBody) => event.clone({ body: decryptedBody }))
        );
      }
      return [event];
    })
  );
};