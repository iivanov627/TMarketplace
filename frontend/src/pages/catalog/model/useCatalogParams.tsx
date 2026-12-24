import { useCallback, useRef, useMemo } from 'react';
import { useSearchParams } from 'react-router';
import type { AttributeFilterValues, AttributeValue } from '../../../entities/product';

export interface CatalogParams {
  q: string;
  categoryId?: string;
  minPrice?: number;
  maxPrice?: number;
  attributes?: AttributeFilterValues;
  sort?: string;
  page: number;
}

export const hasActiveFilters = (p: CatalogParams) =>
  Boolean(p.q) ||
  Boolean(p.categoryId) ||
  p.minPrice !== undefined ||
  p.maxPrice !== undefined ||
  Boolean(p.attributes);

const toPrice = (v: string | null) => {
  if (!v) return undefined;
  const n = Number(v);
  return Number.isFinite(n) && n >= 0 ? n : undefined;
};

const toAttributes = (v: string[] | string | null): AttributeFilterValues | undefined => {
  if (!v) return undefined;
  const rawValues = Array.isArray(v) ? v : [v];

  const result: AttributeFilterValues = {};
  for (const chunk of rawValues) {
    const idx = chunk.indexOf(':');
    if (idx <= 0) continue;

    const key = chunk.slice(0, idx);
    const rawVal = chunk.slice(idx + 1);

    let value: AttributeValue;
    if (rawVal === 'true') value = true;
    else if (rawVal === 'false') value = false;
    else if (rawVal !== '' && Number.isFinite(Number(rawVal))) value = Number(rawVal);
    else value = rawVal;

    const arr = (result[key] ??= []);
    if (!arr.includes(value)) arr.push(value);
  }

  return Object.keys(result).length > 0 ? result : undefined;
};



export function useCatalogParams() {
  const [sp, setSp] = useSearchParams();

  const params = useMemo<CatalogParams>(() => {
    const page = Number(sp.get('page'));
    return {
      q: sp.get('q') ?? '',
      categoryId: sp.get('category') || undefined,
      minPrice: toPrice(sp.get('min')),
      maxPrice: toPrice(sp.get('max')),
      attributes: toAttributes(sp.getAll('attrs')),
      sort: sp.get('sort') || undefined,
      page: Number.isInteger(page) && page > 0 ? page : 1,
    };
  }, [sp]);

    const paramsRef = useRef(params);
  paramsRef.current = params;

  const setSpRef = useRef(setSp);
  setSpRef.current = setSp;

  const update = useCallback(
    (patch: Partial<CatalogParams>, opts?: { push?: boolean }) => {
      const current = paramsRef.current;
      const next = { ...current, ...patch };
      if (!('page' in patch)) next.page = 1;
      if ('categoryId' in patch && patch.categoryId !== current.categoryId && !('attributes' in patch)) {
        next.attributes = undefined;
      }

      const out = new URLSearchParams();
      if (next.q) out.set('q', next.q);
      if (next.categoryId) out.set('category', next.categoryId);
      if (next.minPrice !== undefined) out.set('min', String(next.minPrice));
      if (next.maxPrice !== undefined) out.set('max', String(next.maxPrice));

      if (next.attributes) {
        for (const [key, values] of Object.entries(next.attributes)) {
          for (const val of values) out.append('attrs', `${key}:${String(val)}`);
        }
      }

      if (next.sort) out.set('sort', next.sort);
      if (next.page > 1) out.set('page', String(next.page));
      setSpRef.current(out, { replace: !opts?.push });
    },
    [],
  );

  const reset = useCallback(() => setSp(new URLSearchParams(), { replace: true }), [setSp]);

  return { params, update, reset } as const;
}
