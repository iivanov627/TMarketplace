import {
  Box,
  Button,
  Group,
  Pagination,
  SimpleGrid,
  Stack,
} from "@mantine/core";
import { useDocumentTitle, useDebouncedValue } from "@mantine/hooks";
import { useEffect } from "react";
import { useLocation, useNavigate } from "react-router";

import {
  ProductCard,
  ProductCardSkeleton,
  useProducts,
} from "../../../entities/product";
import { useViewer } from "../../../entities/session";
import { ROUTES } from "../../../shared/config/routes";
import { getErrorMessage } from "../../../shared/lib/errors/getErrorMessage";
import { EmptyState, ErrorState } from "../../../shared/ui";
import { PAGE_SIZE } from "../model/constants";
import { useCatalogParams } from "../model/useCatalogParams";
import { CatalogFilters } from "./CatalogFilters";

const GRID_COLS = { base: 2, sm: 3, md: 4 };

export function CatalogPage() {
  useDocumentTitle("Каталог");

  const navigate = useNavigate();
  const location = useLocation();

  const viewer = useViewer();
  const isGuest = viewer.role === "guest";
  const canBuy = viewer.role === "guest" || viewer.role === "buyer";

  const { params, update, reset } = useCatalogParams();
  const trimmedQ = params.q.trim();
  const [debouncedQ] = useDebouncedValue(trimmedQ, 400);
  const q = trimmedQ === "" ? "" : debouncedQ;

  const { data, isPending, isError, error, refetch, isPlaceholderData } =
    useProducts({
      q: q || undefined,
      categoryId: params.categoryId,
      minPrice: params.minPrice,
      maxPrice: params.maxPrice,
      attributes: params.attributes,
      sort: params.sort,
      page: params.page - 1,
      size: PAGE_SIZE,
    });

  const products = data?.content ?? [];
  const totalPages = data?.totalPages ?? 0;

  useEffect(() => {
    if (totalPages > 0 && params.page > totalPages) {
      update({ page: totalPages });
    }
  }, [totalPages, params.page, update]);

  const hasFilters =
    Boolean(params.q) ||
    Boolean(params.categoryId) ||
    params.minPrice !== undefined ||
    params.maxPrice !== undefined ||
    Boolean(params.attributes);

  const handlePage = (page: number) => {
    update({ page }, { push: true });
    window.scrollTo({ top: 0, behavior: "smooth" });
  };

  const handleAddToCart = (_productId: string) => {
    if (isGuest) {
      navigate(ROUTES.LOGIN, { state: { from: location } });
      return;
    }
  };

  return (
    <Stack gap="md">
      <CatalogFilters value={params} onChange={update} />

      {hasFilters && (
        <Group justify="flex-end">
          <Button variant="subtle" size="compact-sm" onClick={reset}>
            Сбросить фильтры
          </Button>
        </Group>
      )}

      {isError ? (
        <ErrorState
          message={getErrorMessage(error)}
          onRetry={() => refetch()}
        />
      ) : isPending ? (
        <SimpleGrid
          cols={GRID_COLS}
          spacing={{ base: 8, sm: "sm" }}
          verticalSpacing={{ base: 8, sm: "sm" }}
        >
          {Array.from({ length: PAGE_SIZE }, (_, i) => (
            <Box key={i} style={{ minWidth: 0 }}>
              <ProductCardSkeleton />
            </Box>
          ))}
        </SimpleGrid>
      ) : products.length === 0 ? (
        <EmptyState
          message={
            hasFilters
              ? "Ничего не найдено. Попробуйте изменить запрос или фильтры"
              : "В каталоге пока нет товаров"
          }
          actionLabel={hasFilters ? "Сбросить фильтры" : undefined}
          onAction={hasFilters ? reset : undefined}
        />
      ) : (
        <>
          <Box
            opacity={isPlaceholderData ? 0.6 : 1}
            style={{ transition: "opacity 150ms" }}
          >
            <SimpleGrid
              cols={GRID_COLS}
              spacing={{ base: 8, sm: "sm" }}
              verticalSpacing={{ base: 8, sm: "sm" }}
            >
              {products.map((product) => (
                <Box key={product.id} style={{ minWidth: 0 }}>
                  <ProductCard
                    product={product}
                    actions={
                      canBuy ? (
                        <Button
                          fullWidth
                          size="xs"
                          disabled={product.stock <= 0}
                          onClick={() => handleAddToCart(product.id)}
                        >
                          {product.stock <= 0 ? "Нет в наличии" : "В корзину"}
                        </Button>
                      ) : undefined
                    }
                  />
                </Box>
              ))}
            </SimpleGrid>
          </Box>

          {totalPages > 1 && (
            <Group justify="center">
              <Pagination
                total={totalPages}
                value={params.page}
                onChange={handlePage}
              />
            </Group>
          )}
        </>
      )}
    </Stack>
  );
}