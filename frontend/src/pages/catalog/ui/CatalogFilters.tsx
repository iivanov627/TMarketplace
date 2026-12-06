import { CloseButton, Group, Select, Stack } from '@mantine/core';
import { IconArrowsSort } from '@tabler/icons-react';
import { useEffect, useRef, useState } from 'react';

import { SearchInput } from '../../../shared/ui';
import { type CatalogParams } from '../model/useCatalogParams';
import { FiltersDrawerButton } from './FiltersDrawerButton';
import { DEFAULT_SORT } from '../model/constants';

interface Props {
  value: CatalogParams;
  onChange: (patch: Partial<CatalogParams>) => void;
}

const SORT_OPTIONS = [
  { value: DEFAULT_SORT, label: 'Новинки' },
  { value: 'price,asc', label: 'Дешевле' },
  { value: 'price,desc', label: 'Дороже' },
];

export function CatalogFilters({ value, onChange }: Props) {
  const [q, setQ] = useState(value.q);
  const committed = useRef(value.q);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  const cancelPending = () => clearTimeout(timer.current);

  useEffect(() => cancelPending, []);

  useEffect(() => {
    if (value.q !== committed.current) {
      committed.current = value.q;
      setQ(value.q);
    }
  }, [value.q]);

  const handleSearch = (next: string) => {
    setQ(next);
    cancelPending();
    timer.current = setTimeout(() => {
      const trimmed = next.trim();
      committed.current = trimmed;
      onChange({ q: trimmed });
    }, 400);
  };

  const handleResetSearch = () => {
    cancelPending();
    committed.current = '';
    setQ('');
    onChange({ q: '' });
  };

  return (
    <Stack gap="xs">
      <SearchInput
        placeholder="Найти товар"
        value={q}
        rightSection={
          q ? (
            <CloseButton
              size="sm"
              aria-label="Сбросить поиск"
              onClick={handleResetSearch}
            />
          ) : null
        }
        onChange={(event) => handleSearch(event.currentTarget.value)}
      />

      <Group grow gap="xs" wrap="nowrap">
        <Select
          size="sm"
          radius="md"
          leftSection={<IconArrowsSort size={16} />}
          rightSection={null}
          rightSectionWidth={12}
          data={SORT_OPTIONS}
          value={value.sort ?? DEFAULT_SORT}
          onChange={(sort) =>
            onChange({ sort: !sort || sort === DEFAULT_SORT ? undefined : sort })
          }
          allowDeselect={false}
          styles={{
            input: {
              fontWeight: 400,
              color: 'var(--mantine-color-text)',
            },
          }}
        />

        <FiltersDrawerButton value={value} onChange={onChange} />
      </Group>
    </Stack>
  );
}