import { keepPreviousData, queryOptions, useQuery } from '@tanstack/react-query';

import type { ProductsFilterParams } from '../model/types';
import { productApi } from './productApi';

export const productKeys = {
  all: ['products'] as const,
  list: (params: ProductsFilterParams) => [...productKeys.all, 'list', params] as const,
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
    queryKey: [...productKeys.all, 'details', id] as const,
    queryFn: ({ signal }) => productApi.getProductById(id, signal),
    enabled: Boolean(id),
    staleTime: 60_000,
  });

export const useProduct = (id: string) => {
  return useQuery(productDetailsQuery(id));
};

export const categoriesQuery = () =>
  queryOptions({
    queryKey: ['categories'] as const,
    queryFn: ({ signal }) => productApi.getCategories(signal),
    staleTime: 5 * 60 * 1000,
  });

export const useCategories = () => {
  return useQuery(categoriesQuery());
};

export const categoryTreeQuery = () =>
  queryOptions({
    queryKey: ['categories', 'tree'] as const,
    queryFn: ({ signal }) => productApi.getCategoryTree(signal),
    staleTime: 5 * 60 * 1000,
  });

export const useCategoryTree = () => {
  return useQuery(categoryTreeQuery());
};

