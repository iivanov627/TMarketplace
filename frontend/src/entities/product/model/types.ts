export type ProductStatus =
  | 'DRAFT'
  | 'PENDING_MODERATION'
  | 'PUBLISHED'
  | 'REJECTED'
  | 'ARCHIVED'
  | 'HIDDEN'
  | 'DELETED'
  | 'APPROVED';

export type AttributeValue = string | number | boolean;
export type AttributeFilterValues = Record<string, AttributeValue[]>;

export interface Product {
  id: string;
  sellerId: string;
  categoryId: string;
  name: string;
  description: string;
  price: number;
  stock: number;
  status: ProductStatus;
  attributes?: Record<string, AttributeValue | null>;
  imageUrls?: string[]; 
}

export type AttributeType = 'STRING' | 'NUMBER' | 'INTEGER' | 'BOOLEAN' | 'ENUM';

export interface CategoryAttribute {
  name: string;
  type: AttributeType;
  required?: boolean;
  unit?: string;
  options?: string[];
}

export interface Category {
  id: string;
  name: string;
  parentId?: string;
  attributes?: CategoryAttribute[];
}

export interface CategoryTreeNode extends Category {
  children: CategoryTreeNode[];
}

export interface ProductsFilterParams {
  q?: string;
  categoryId?: string;
  minPrice?: number;
  maxPrice?: number;
  attributes?: AttributeFilterValues;
  page?: number;
  size?: number;
  sort?: string;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
  first: boolean;
  last: boolean;
  empty: boolean;
  numberOfElements?: number;
  pageable?: unknown;
  sort?: unknown;
}

export interface AttributeFilterItem {
  name: string;
  type: AttributeType;
  unit?: string;
  options?: string[];
  values?: string[];
  min?: number;
  max?: number;
}

export interface CategoryFiltersResponse {
  categoryId: string;
  filters: AttributeFilterItem[];
}

