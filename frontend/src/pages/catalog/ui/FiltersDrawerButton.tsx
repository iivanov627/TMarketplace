import {
  Badge,
  Box,
  Button,
  Collapse,
  Divider,
  Drawer,
  Group,
  NumberInput,
  ScrollArea,
  Stack,
  Switch,
  Text,
  UnstyledButton,
  Loader,
  Chip,
} from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import {
  IconAdjustmentsHorizontal,
  IconCheck,
  IconChevronDown,
  IconChevronRight,
} from '@tabler/icons-react';
import { useEffect, useState } from 'react';

import {
  useCategoryFilters,
  useCategoryTree,
  type CategoryTreeNode,
} from '../../../entities/product';

import type { AttributeFilterItem, AttributeFilterValues, AttributeValue } from '../../../entities/product';
import type { CatalogParams } from '../model/useCatalogParams';


interface Props {
  value: CatalogParams;
  onChange: (patch: Partial<CatalogParams>) => void;
}

const toNumber = (v: number | string) =>
  typeof v === 'number' && !Number.isNaN(v) ? v : undefined;

function findCategoryPath(nodes: CategoryTreeNode[], targetId: string): string[] | null {
  for (const node of nodes) {
    if (node.id === targetId) return [node.id];
    if (node.children?.length) {
      const path = findCategoryPath(node.children, targetId);
      if (path) return [node.id, ...path];
    }
  }
  return null;
}

function CategoryRow({
  label,
  selected,
  level = 0,
  hasChildren = false,
  expanded = false,
  onToggleExpand,
  onClick,
}: {
  label: string;
  selected: boolean;
  level?: number;
  hasChildren?: boolean;
  expanded?: boolean;
  onToggleExpand?: () => void;
  onClick: () => void;
}) {
  return (
    <UnstyledButton
      w="100%"
      py={8}
      px="sm"
      pl={12 + level * 16}
      style={{
        borderRadius: 'var(--mantine-radius-md)',
        backgroundColor: selected ? 'var(--mantine-color-yellow-1)' : 'transparent',
      }}
      onClick={onClick}
    >
      <Group justify="space-between" wrap="nowrap" gap="xs">
        <Group gap={6} wrap="nowrap" style={{ minWidth: 0 }}>
          {hasChildren ? (
            <Box
              c="dimmed"
              display="flex"
              onClick={(e) => {
                e.stopPropagation();
                onToggleExpand?.();
              }}
            >
              {expanded ? <IconChevronDown size={16} /> : <IconChevronRight size={16} />}
            </Box>
          ) : (
            <Box w={16} />
          )}
          <Text size="sm" fw={selected ? 600 : 400} truncate>
            {label}
          </Text>
        </Group>

        {selected && <IconCheck size={16} color="var(--mantine-color-yellow-7)" />}
      </Group>
    </UnstyledButton>
  );
}

function CategoryTreeItem({
  node,
  level = 0,
  selectedId,
  expandedIds,
  onToggleExpand,
  onSelect,
}: {
  node: CategoryTreeNode;
  level?: number;
  selectedId?: string;
  expandedIds: Set<string>;
  onToggleExpand: (id: string) => void;
  onSelect: (id?: string) => void;
}) {
  const hasChildren = Boolean(node.children?.length);
  const isExpanded = expandedIds.has(node.id);

  return (
    <Box>
      <CategoryRow
        label={node.name}
        selected={selectedId === node.id}
        level={level}
        hasChildren={hasChildren}
        expanded={isExpanded}
        onToggleExpand={() => onToggleExpand(node.id)}
        onClick={() => {
          onSelect(node.id);
          if (hasChildren && !isExpanded) onToggleExpand(node.id);
        }}
      />

      {hasChildren && (
        <Collapse expanded={isExpanded}>
          <Stack gap={2} mt={2}>
            {node.children.map((child) => (
              <CategoryTreeItem
                key={child.id}
                node={child}
                level={level + 1}
                selectedId={selectedId}
                expandedIds={expandedIds}
                onToggleExpand={onToggleExpand}
                onSelect={onSelect}
              />
            ))}
          </Stack>
        </Collapse>
      )}
    </Box>
  );
}

function AttributeField({
  attr,
  value,
  onChange,
}: {
  attr: AttributeFilterItem;
  value: AttributeValue[] | undefined;
  onChange: (values: AttributeValue[] | undefined) => void;
}) {
  const label = attr.unit ? `${attr.name}, ${attr.unit}` : attr.name;

   if (attr.type === 'ENUM' || attr.type === 'STRING') {
    const data = attr.values?.length
      ? attr.values
      : attr.type === 'ENUM'
        ? attr.options
        : undefined;
    if (!data?.length) return null;

    const selected = (value ?? []).map(String);

    return (
      <Stack gap={6}>
        <Text size="sm" fw={500}>
          {label}
        </Text>
        <Chip.Group
          multiple
          value={selected}
          onChange={(vals) => onChange(vals.length ? vals : undefined)}
        >
          <Group gap="xs">
            {data.map((item) => (
              <Chip
                key={String(item)}
                value={String(item)}
                variant="outline"
                color="yellowBrand"
                radius="md"
                size="sm"
              >
                {String(item)}
              </Chip>
            ))}
          </Group>
        </Chip.Group>
      </Stack>
    );
  }

  if (attr.type === 'BOOLEAN') {
    return (
      <Switch
        label={label}
        checked={value?.[0] === true}
        onChange={(e) => onChange(e.currentTarget.checked ? [true] : undefined)}
      />
    );
  }

  if (attr.type === 'NUMBER' || attr.type === 'INTEGER') {
    const hasRange = attr.min !== undefined && attr.max !== undefined;
    return (
      <NumberInput
        label={label}
        description={hasRange ? `от ${attr.min} до ${attr.max}` : undefined}
        placeholder="Введите значение"
        allowDecimal={attr.type === 'NUMBER'}
        min={0}
        value={typeof value?.[0] === 'number' ? value[0] : ''}
        onChange={(v) => {
          const n = toNumber(v);
          onChange(n === undefined ? undefined : [n]);
        }}
      />
    );
  }

  return null;
}


export function FiltersDrawerButton({ value, onChange }: Props) {
  const { data: tree = [] } = useCategoryTree();
  const [opened, { open, close }] = useDisclosure(false);

  const [categoryId, setCategoryId] = useState(value.categoryId);
  const [min, setMin] = useState<number | ''>(value.minPrice ?? '');
  const [max, setMax] = useState<number | ''>(value.maxPrice ?? '');
  const [attrs, setAttrs] = useState<AttributeFilterValues>(value.attributes ?? {});
  const [expandedIds, setExpandedIds] = useState<Set<string>>(new Set());

  const [isRootExpanded, setIsRootExpanded] = useState(true);

    const {
    data: filtersData,
    isLoading: filtersLoading,
    isError: filtersError,
    refetch: refetchFilters,
  } = useCategoryFilters(categoryId, opened);

  const categoryAttributes = filtersData?.filters ?? [];

  // Синхронизация локального состояния с value при открытии Drawer
  useEffect(() => {
    if (!opened) return;
    setCategoryId(value.categoryId);
    setMin(value.minPrice ?? '');
    setMax(value.maxPrice ?? '');
    setAttrs(value.attributes ?? {});
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [opened]);

  // Автоматическое раскрытие пути к выбранной категории
  useEffect(() => {
    if (!opened) return;

    if (value.categoryId && tree.length) {
      const path = findCategoryPath(tree, value.categoryId);
      setExpandedIds(path ? new Set(path) : new Set());
    } else {
      // категория не выбрана — стартуем со свёрнутым деревом
      setExpandedIds(new Set());
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [opened, tree]);




  const invalidRange = min !== '' && max !== '' && min > max;

  const activeCount =
    Number(Boolean(value.categoryId)) +
    Number(value.minPrice !== undefined) +
    Number(value.maxPrice !== undefined) +
    Object.keys(value.attributes ?? {}).length;

  const handleSelectCategory = (nextId?: string) => {
    if (nextId !== categoryId) {
      setCategoryId(nextId);
      setAttrs({});
    }
  };


  const handleToggleExpand = (id: string) => {
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const handleAttrChange = (name: string, vals: AttributeValue[] | undefined) => {
    setAttrs((prev) => {
      const next = { ...prev };
      if (!vals || vals.length === 0) delete next[name];
      else next[name] = vals;
      return next;
    });
  };

  const handleApply = () => {
    if (invalidRange) return;
    onChange({
      categoryId,
      minPrice: min === '' ? undefined : min,
      maxPrice: max === '' ? undefined : max,
      attributes: Object.keys(attrs).length > 0 ? attrs : undefined,
    });
    close();
  };

  const hasDraftFilters =
    Boolean(categoryId) ||
    min !== '' ||
    max !== '' ||
    Object.keys(attrs).length > 0;

    const isDirty =
    categoryId !== value.categoryId ||
    (min === '' ? undefined : min) !== value.minPrice ||
    (max === '' ? undefined : max) !== value.maxPrice ||
    JSON.stringify(attrs) !== JSON.stringify(value.attributes ?? {});

    const showApply = isDirty;  
    
    const handleClearDraft = () => {
        setCategoryId(undefined);
        setMin('');
        setMax('');
        setAttrs({});
};

  return (
    <>
      <Button
        fullWidth
        variant='default'
        color={activeCount > 0 ? 'yellowBrand' : undefined}
        size="sm"
        fw={400}
        leftSection={<IconAdjustmentsHorizontal size={16} color="var(--mantine-color-dimmed)" />}
        rightSection={
            activeCount > 0 ? (
            <Badge size="xs" circle color="yellowBrand" c="dark">
                {activeCount}
            </Badge>
            ) : undefined
        }
        onClick={open}
        styles={{
            inner: {
            justifyContent: 'flex-start',
            },
        }}
        >
        Фильтры
        </Button>

      <Drawer
        opened={opened}
        onClose={close}
        position="bottom"
        size="85%"
        styles={{
        title: { flex: 1 },
        }}
        title={
        <Group justify="space-between" align="center" pr="xs">
            <Text fw={700} size="lg">
            Фильтры
            </Text>
            {hasDraftFilters && (
            <Button
                variant="subtle"
                color="gray"
                size="compact-sm"
                onClick={handleClearDraft}
            >
                Сбросить
            </Button>
            )}
        </Group>
        }
      >
        <Stack gap="lg" pb="md">
          <Stack gap={6}>
            <Text size="sm" fw={600}>
              Цена, бонусы
            </Text>
            <Group grow gap="sm" align="flex-start">
              <NumberInput
                placeholder="От"
                min={0}
                allowNegative={false}
                value={min}
                error={invalidRange ? 'Неверный диапазон' : undefined}
                onChange={(v) => setMin(toNumber(v) ?? '')}
              />
              <NumberInput
                placeholder="До"
                min={0}
                allowNegative={false}
                value={max}
                error={invalidRange}
                onChange={(v) => setMax(toNumber(v) ?? '')}
              />
            </Group>
          </Stack>

          <Divider />

          <Stack gap={6}>
            <Text size="sm" fw={600}>
              Категория
            </Text>
            <ScrollArea.Autosize mah={220} type="auto">
              <Stack gap={2}>
             <CategoryRow
               label="Все категории"
               selected={!categoryId}
               hasChildren={tree.length > 0}
               expanded={isRootExpanded}
               onToggleExpand={() => setIsRootExpanded((prev) => !prev)}
               onClick={() => handleSelectCategory(undefined)}
             />
             <Collapse expanded={isRootExpanded}>
               <Stack gap={2} mt={2}>
                 {tree.map((node) => (
                   <CategoryTreeItem
                     key={node.id}
                     node={node}
                     level={1}
                     selectedId={categoryId}
                     expandedIds={expandedIds}
                     onToggleExpand={handleToggleExpand}
                     onSelect={handleSelectCategory}
                   />
                 ))}
               </Stack>
             </Collapse>
           </Stack>
            </ScrollArea.Autosize>

                        {!categoryId && (
              <Text size="xs" c="dimmed" mt="xs">
                Выберите категорию, чтобы уточнить характеристики
              </Text>
            )}

            {filtersLoading && (
              <Group justify="center" mt="sm">
                <Loader size="sm" />
              </Group>
            )}

            {filtersError && (
              <Group justify="space-between" mt="sm" wrap="nowrap">
                <Text size="sm" c="red">
                  Не удалось загрузить характеристики
                </Text>
                <Button variant="subtle" size="compact-sm" onClick={() => refetchFilters()}>
                  Повторить
                </Button>
              </Group>
            )}

            {categoryAttributes.length > 0 && (
              <Stack gap="sm" mt="sm">
                {categoryAttributes.map((attr) => (
                  <AttributeField
                    key={attr.name}
                    attr={attr}
                    value={attrs[attr.name]}
                    onChange={(vals) => handleAttrChange(attr.name, vals)}
                  />
                ))}
              </Stack>
            )}


          </Stack>
        </Stack>

        <Button
         fullWidth
         size="md"
         mt="sm"
         variant={showApply ? 'filled' : 'default'}
         disabled={invalidRange}
         onClick={showApply ? handleApply : close}
       >
         {showApply ? 'Применить' : 'Закрыть'}
       </Button>
      </Drawer>
    </>
  );
}