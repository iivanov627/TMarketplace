import { Badge, Box, Button, Divider, Group, Stack, Text, Title } from '@mantine/core';
import { useDocumentTitle } from '@mantine/hooks';
import { IconArrowLeft, IconShoppingCart } from '@tabler/icons-react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';

import { useCategories, useProduct, type AttributeValue } from '../../../entities/product';
import { useViewer } from '../../../entities/session';
import { isApiError } from '../../../shared/api';
import { ROUTES } from '../../../shared/config/routes';
import { getErrorMessage } from '../../../shared/lib/errors/getErrorMessage';
import { useGoBack } from '../../../shared/lib/navigation/useGoBack';
import { Amount, CircleIconButton, EmptyState, ErrorState } from '../../../shared/ui';
import { ProductPageSkeleton } from './ProductPageSkeleton';
import { ProductGallery } from './ProductGallery';

function formatAttributeValue(value: string | number | boolean, unit?: string): string {
  if (typeof value === 'boolean') return value ? 'Да' : 'Нет';
  return unit ? `${value} ${unit}` : String(value);
}

export function ProductPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const goBack = useGoBack(ROUTES.CATALOG);

  const viewer = useViewer();
  const isGuest = viewer.role === 'guest';
  const canBuy = viewer.role === 'guest' || viewer.role === 'buyer';

  const { data: product, isPending, isError, error, refetch } = useProduct(id);
  const { data: categories = [] } = useCategories();

  useDocumentTitle(product?.name ?? 'Товар');

  const handleAddToCart = () => {
    if (isGuest) {
      navigate(ROUTES.LOGIN, { state: { from: location } });
      return;
    }
  };

  if (isError) {
    if ((isApiError(error) && error.isNotFound) || error?.message === 'Товар не найден') {
      return (
        <EmptyState
          message="Товар не найден. Возможно, он был снят с продажи."
          actionLabel="Вернуться в каталог"
          onAction={() => navigate(ROUTES.CATALOG)}
        />
      );
    }
    return <ErrorState message={getErrorMessage(error)} onRetry={() => refetch()} />;
  }

  if (isPending || !product) {
    return <ProductPageSkeleton />;
  }

  const isOutOfStock = product.stock <= 0;
  const category = categories.find((c) => c.id === product.categoryId);

  // Фильтруем только заполненные характеристики товара
  const attributeEntries = Object.entries(product.attributes ?? {}).filter(
  (entry): entry is [string, AttributeValue] =>
    entry[1] !== null && entry[1] !== undefined && entry[1] !== '',
  );

  return (
    <Stack gap="md" pb={canBuy ? 96 : 'xl'}>
      <Box
        pos="relative"
        mx="calc(var(--mantine-spacing-md) * -1)"
        mt="calc(var(--mantine-spacing-md) * -1)"
      >
        <ProductGallery images={product.imageUrls} alt={product.name} />
        <Box pos="absolute" top={12} left={12}>
          <CircleIconButton aria-label="Назад в каталог" onClick={goBack}>
            <IconArrowLeft size={20} />
          </CircleIconButton>
        </Box>
      </Box>

      <Stack gap={6} pt={4}>
        <Group justify="space-between" align="center">
          <Amount value={product.price} variant="bonus" fz={22} fw={700} />
          {isOutOfStock ? (
            <Badge color="gray" variant="light">
              Нет в наличии
            </Badge>
          ) : (
            <Text size="xs" c="dimmed">
              В наличии: {product.stock} шт.
            </Text>
          )}
        </Group>

        <Divider color="gray.2" my={4} />

        {category && (
          <Badge
            component={Link}
            to={`${ROUTES.CATALOG}?category=${category.id}`}
            variant="light"
            color="gray"
            w="fit-content"
            style={{ cursor: 'pointer', textTransform: 'none' }}
          >
            {category.name}
          </Badge>
        )}

        <Title order={1} fz={18} lh={1.3}>
          {product.name}
        </Title>
      </Stack>


      {product.description && (
        <Stack gap={6}>
          <Title order={2} fz={16}>
            Описание
          </Title>
          <Text size="sm" c="gray.7" style={{ whiteSpace: 'pre-line' }}>
            {product.description}
          </Text>
        </Stack>
      )}

      {attributeEntries.length > 0 && (
        <Stack gap="xs">
          <Title order={2} fz={16}>
            Характеристики
          </Title>
          <Stack gap={6}>
            {attributeEntries.map(([key, val], index) => {
              const meta = Array.isArray(category?.attributes) ? category.attributes.find((a) => a.name === key) : undefined;
              return (
                <Box key={key}>
                  <Group justify="space-between" wrap="nowrap" py={4}>
                    <Text size="sm" c="dimmed">
                      {key}
                    </Text>
                    <Text size="sm" fw={500} ta="right">
                      {formatAttributeValue(val, meta?.unit)}
                    </Text>
                  </Group>
                  {index < attributeEntries.length - 1 && <Divider color="gray.2" />}
                </Box>
              );
            })}
          </Stack>
        </Stack>
      )}

    {canBuy && (
     <Box
       pos="fixed"
       left={0}
       right={0}
       bottom={62} 
       px="md"
       pt="xs"
       pb="xs"
       bg="white"
       style={{
         borderTop: '1px solid var(--mantine-color-gray-2)',
         borderRadius: '16px 16px 0 0',
         zIndex: 100,
       }}
     >
       <Button
         fullWidth
         size="lg"
         leftSection={<IconShoppingCart size={20} />}
         disabled={isOutOfStock}
         onClick={handleAddToCart}
       >
         {isOutOfStock ? 'Нет в наличии' : 'Добавить в корзину'}
       </Button>
       {isGuest && !isOutOfStock && (
         <Text size="xs" c="dimmed" ta="center" mt={4}>
           Войдите в аккаунт, чтобы добавить товар в корзину
         </Text>
       )}
     </Box>
    )}


    </Stack>
  );
}
