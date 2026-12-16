// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it } from 'vitest';
import { draftErrors, draftFromType, newDraft, toDefinition, type TypeDetail } from './typeDraft';

const point: TypeDetail = {
  path: '/geo/Point',
  name: 'Point',
  category: '/geo',
  kind: 'struct',
  length: 8,
  packed: false,
  size: 8,
  fields: [
    { name: 'x', type: '/int', typeName: 'int', offset: 0, length: 4 },
    { name: 'y', type: '/int', typeName: 'int', offset: 4, length: 4, comment: 'down' },
  ],
};

describe('type drafts', () => {
  it('round-trips an unpacked structure with offsets and size', () => {
    const draft = draftFromType(point);
    expect(draft.fields.map((f) => f.offset)).toEqual(['0', '4']);
    expect(draftErrors(draft)).toEqual([]);
    expect(toDefinition(draft)).toEqual({
      kind: 'struct',
      packed: false,
      size: 8,
      fields: [
        { name: 'x', type: 'int', offset: 0 },
        { name: 'y', type: 'int', offset: 4, comment: 'down' },
      ],
    });
  });

  it('leaves offsets out of packed structures', () => {
    const draft = { ...newDraft('struct', '/net/Header'), fields: [{ name: 'magic', type: 'uint', offset: '8', comment: '' }] };
    expect(toDefinition(draft)).toEqual({ kind: 'struct', packed: true, fields: [{ name: 'magic', type: 'uint' }] });
  });

  it('reads hex offsets and enum values', () => {
    const draft = { ...draftFromType(point), packed: false };
    draft.fields[1] = { ...draft.fields[1], offset: '0x10' };
    expect((toDefinition(draft).fields as { offset: number }[])[1].offset).toBe(16);
    const proto = { ...newDraft('enum', '/net/Proto'), values: [{ name: 'UDP', value: '0x11', comment: '' }] };
    expect(toDefinition(proto)).toEqual({ kind: 'enum', size: 4, values: [{ name: 'UDP', value: 17 }] });
  });

  it('builds typedefs and unions', () => {
    expect(toDefinition({ ...newDraft('typedef', '/net/port_t'), base: 'ushort' })).toEqual({ kind: 'typedef', type: 'ushort' });
    expect(toDefinition(newDraft('union', '/u/U'))).toEqual({ kind: 'union', fields: [{ name: 'field_0', type: 'int' }] });
  });

  it('reports every problem in plain words', () => {
    const bad = {
      ...newDraft('struct', 'Header'),
      fields: [
        { name: '1st', type: 'int', offset: '', comment: '' },
        { name: 'a', type: '', offset: 'x', comment: '' },
        { name: 'a', type: 'int', offset: '', comment: '' },
      ],
    };
    const errors = draftErrors(bad);
    expect(errors).toContain('The path must look like /category/Name.');
    expect(errors).toContain('Field 1: the name must be a C identifier.');
    expect(errors).toContain('Field 2: choose a type.');
    expect(errors).toContain('Field 2: the offset must be a number.');
    expect(errors).toContain('Field 3: "a" is used twice.');
    expect(draftErrors({ ...newDraft('enum', '/e/E'), size: 3 })).toContain('An enum is 1, 2, 4 or 8 bytes.');
  });
});
