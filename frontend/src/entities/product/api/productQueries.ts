import { keepPreviousData, queryOptions, useQuery } from '@tanstack/react-query';

import type { ProductsFilterParams } from '../model/types';
import { productApi } from './productApi';

export const productKeys = {
  all: ['products'] as const,
  lists: () => [...productKeys.all, 'list'] as const,
  list: (params: ProductsFilterParams) => [...productKeys.lists(), params] as const,
  detail: (id: string) => [...productKeys.all, 'detail', id] as const,
};

export const productListQuery = (params: ProductsFilterParams) =>
  queryOptions({
    queryKey: productKeys.list(params),
    queryFn: ({ signal }) => productApi.getProducts(params, signal),
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });

export const useProducts = (params: ProductsFilterParams) => {
  return useQuery(productListQuery(params));
};

export const productDetailsQuery = (id: string) =>
  queryOptions({
    queryKey: productKeys.detail(id),
    queryFn: ({ signal }) => productApi.getProductById(id, signal),
    enabled: Boolean(id),
    staleTime: 60_000,
  });

export const useProduct = (id: string) => {
  return useQuery(productDetailsQuery(id));
};

export const categoryKeys = {
  all: ['categories'] as const,
  flat: () => [...categoryKeys.all, 'flat'] as const,
  tree: () => [...categoryKeys.all, 'tree'] as const,
  filters: (categoryId: string) => [...categoryKeys.all, 'filters', categoryId] as const,
};

export const categoriesQuery = () =>
  queryOptions({
    queryKey: categoryKeys.flat(),
    queryFn: ({ signal }) => productApi.getCategories(signal),
    staleTime: 5 * 60 * 1000,
  });

export const useCategories = () => {
  return useQuery(categoriesQuery());
};

export const categoryTreeQuery = () =>
  queryOptions({
    queryKey: categoryKeys.tree(),
    queryFn: ({ signal }) => productApi.getCategoryTree(signal),
    staleTime: 5 * 60 * 1000,
  });

export const useCategoryTree = () => {
  return useQuery(categoryTreeQuery());
};

export const categoryFiltersQuery = (categoryId: string) =>
  queryOptions({
    queryKey: categoryKeys.filters(categoryId),
    queryFn: ({ signal }) => productApi.getCategoryFilters(categoryId, signal),
    staleTime: 60_000,
  });

export const useCategoryFilters = (categoryId: string | undefined, enabled = true) =>
  useQuery({
    ...categoryFiltersQuery(categoryId ?? ''),
    enabled: enabled && Boolean(categoryId),
  });
