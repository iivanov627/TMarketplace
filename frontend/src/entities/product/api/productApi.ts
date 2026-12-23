import { apiClient } from '../../../shared/api';
import type {
  Category,
  CategoryTreeNode,
  PageResponse,
  Product,
  ProductsFilterParams,
  CategoryFiltersResponse,
} from '../model/types';


export const productApi = {
  async getProducts(params: ProductsFilterParams, signal?: AbortSignal): Promise<PageResponse<Product>> {
    const cleanParams: Record<string, string | number> = {
      page: params.page ?? 0,
      size: params.size ?? 12,
    };

    if (params.q?.trim()) cleanParams.q = params.q.trim();
    if (params.categoryId) cleanParams.categoryId = params.categoryId;
    if (params.minPrice !== undefined) cleanParams.minPrice = params.minPrice;
    if (params.maxPrice !== undefined) cleanParams.maxPrice = params.maxPrice;
    if (params.sort) cleanParams.sort = params.sort;
    if (params.attributes && Object.keys(params.attributes).length > 0) {
      cleanParams.attributes = JSON.stringify(params.attributes);
    }

    const { data } = await apiClient.get<PageResponse<Product>>('/products', {
      params: cleanParams,
      signal,
      skipAuth: true,
    });
    return data;
  },

  async getProductById(productId: string, signal?: AbortSignal): Promise<Product> {
    const { data } = await apiClient.get<Product>(`/products/${productId}`, {
      signal,
      skipAuth: true,
    });
    return data;
  },

  async getCategories(signal?: AbortSignal): Promise<Category[]> {
    const { data } = await apiClient.get<Category[]>('/categories', {
      signal,
      skipAuth: true,
    });
    return data;
  },

  async getCategoryTree(signal?: AbortSignal): Promise<CategoryTreeNode[]> {
    const { data } = await apiClient.get<CategoryTreeNode[]>('/categories/tree', {
      signal,
      skipAuth: true,
    });
    return data;
  },

  async getCategoryFilters(categoryId: string, signal?: AbortSignal): Promise<CategoryFiltersResponse> {
    const { data } = await apiClient.get<CategoryFiltersResponse>(
      `/categories/${categoryId}/filters`,
      {
        signal,
        skipAuth: true,
      }
    );
    return data;
  },

  async uploadProductImage(productId: string, file: File): Promise<void> {
    const formData = new FormData();
    formData.append('file', file);

    await apiClient.post(`/products/${productId}/images`, formData, {
      headers: { 'Content-Type': undefined },
    });
  },
};
