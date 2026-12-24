import { CloseButton, Group, Select, Stack } from '@mantine/core';
import { IconArrowsSort } from '@tabler/icons-react';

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

  return (
    <Stack gap="xs">
      <SearchInput
        placeholder="Найти товар"
        value={value.q}
        radius={'lg'}
        rightSection={
          value.q ? (
            <CloseButton
              size="sm"
              aria-label="Сбросить поиск"
              onClick={() => onChange({ q: '' })}
            />
          ) : null
        }
        onChange={(event) => onChange({ q: event.currentTarget.value })}
      />

      <Group grow gap="xs" wrap="nowrap">
        <Select
          size="sm"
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