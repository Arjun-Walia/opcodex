// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// The structure, union, enum and typedef editor's working copy, and its type.define payload.

export type EditableKind = 'struct' | 'union' | 'enum' | 'typedef';

export interface FieldDraft {
  name: string;
  type: string;
  /** Empty means "right after the previous field". */
  offset: string;
  comment: string;
}

export interface ValueDraft {
  name: string;
  value: string;
  comment: string;
}

export interface TypeDraft {
  path: string;
  kind: EditableKind;
  packed: boolean;
  /** Enum width in bytes, or a fixed structure size (0 = as large as its fields). */
  size: number;
  fields: FieldDraft[];
  values: ValueDraft[];
  base: string;
}

/** A type as type.get describes it. */
export interface TypeDetail {
  path: string;
  name: string;
  category: string;
  kind: string;
  length: number;
  displayName?: string;
  packed?: boolean;
  size?: number;
  type?: string;
  fields?: { name: string; type: string; typeName?: string; offset: number; length: number; comment?: string }[];
  values?: { name: string; value: number; comment?: string }[];
}

export const EDITABLE: EditableKind[] = ['struct', 'union', 'enum', 'typedef'];

export function isEditable(kind: string): kind is EditableKind {
  return (EDITABLE as string[]).includes(kind);
}

export function newDraft(kind: EditableKind, path: string): TypeDraft {
  return {
    path,
    kind,
    packed: kind === 'struct',
    size: kind === 'enum' ? 4 : 0,
    fields: kind === 'struct' || kind === 'union' ? [{ name: 'field_0', type: 'int', offset: '', comment: '' }] : [],
    values: kind === 'enum' ? [{ name: 'VALUE_0', value: '0', comment: '' }] : [],
    base: kind === 'typedef' ? 'int' : '',
  };
}

export function draftFromType(detail: TypeDetail): TypeDraft {
  const kind = isEditable(detail.kind) ? detail.kind : 'struct';
  const packed = !!detail.packed;
  return {
    path: detail.path,
    kind,
    packed,
    size: kind === 'enum' ? detail.size ?? detail.length : packed ? 0 : detail.size ?? 0,
    fields: (detail.fields ?? []).map((f) => ({
      name: f.name,
      type: f.typeName ?? f.type,
      offset: packed || kind === 'union' ? '' : String(f.offset),
      comment: f.comment ?? '',
    })),
    values: (detail.values ?? []).map((v) => ({ name: v.name, value: String(v.value), comment: v.comment ?? '' })),
    base: detail.type ?? '',
  };
}

const IDENT = /^[A-Za-z_][A-Za-z0-9_]*$/;

function parseNumber(text: string): number | null {
  const t = text.trim();
  if (!/^-?(0x[0-9a-f]+|\d+)$/i.test(t)) return null;
  const negative = t.startsWith('-');
  const body = negative ? t.slice(1) : t;
  const n = body.toLowerCase().startsWith('0x') ? parseInt(body.slice(2), 16) : parseInt(body, 10);
  return negative ? -n : n;
}

/** Problems a person must fix before saving; empty when the draft can be sent. */
export function draftErrors(d: TypeDraft): string[] {
  const errors: string[] = [];
  if (!/^\/(.+\/)?[^/]+$/.test(d.path.trim())) errors.push('The path must look like /category/Name.');
  if (d.kind === 'typedef' && !d.base.trim()) errors.push('Choose the type this name stands for.');
  if (d.kind === 'struct' || d.kind === 'union') {
    if (d.fields.length === 0) errors.push('Add at least one field.');
    const seen = new Set<string>();
    d.fields.forEach((f, i) => {
      const label = `Field ${i + 1}`;
      if (!IDENT.test(f.name.trim())) errors.push(`${label}: the name must be a C identifier.`);
      else if (seen.has(f.name.trim())) errors.push(`${label}: "${f.name.trim()}" is used twice.`);
      seen.add(f.name.trim());
      if (!f.type.trim()) errors.push(`${label}: choose a type.`);
      if (f.offset.trim() && (parseNumber(f.offset) ?? -1) < 0) errors.push(`${label}: the offset must be a number.`);
    });
  }
  if (d.kind === 'enum') {
    if (![1, 2, 4, 8].includes(d.size)) errors.push('An enum is 1, 2, 4 or 8 bytes.');
    const seen = new Set<string>();
    d.values.forEach((v, i) => {
      if (!IDENT.test(v.name.trim())) errors.push(`Value ${i + 1}: the name must be a C identifier.`);
      else if (seen.has(v.name.trim())) errors.push(`Value ${i + 1}: "${v.name.trim()}" is used twice.`);
      seen.add(v.name.trim());
      if (parseNumber(v.value) === null) errors.push(`Value ${i + 1}: the value must be a number.`);
    });
  }
  return errors;
}

/** The `definition` for type.define. Call only when draftErrors is empty. */
export function toDefinition(d: TypeDraft): Record<string, unknown> {
  const comment = (text: string) => (text.trim() ? { comment: text.trim() } : {});
  switch (d.kind) {
    case 'typedef':
      return { kind: 'typedef', type: d.base.trim() };
    case 'enum':
      return {
        kind: 'enum',
        size: d.size,
        values: d.values.map((v) => ({ name: v.name.trim(), value: parseNumber(v.value), ...comment(v.comment) })),
      };
    case 'union':
      return { kind: 'union', fields: d.fields.map((f) => ({ name: f.name.trim(), type: f.type.trim(), ...comment(f.comment) })) };
    default:
      return {
        kind: 'struct',
        packed: d.packed,
        ...(!d.packed && d.size > 0 ? { size: d.size } : {}),
        fields: d.fields.map((f) => ({
          name: f.name.trim(),
          type: f.type.trim(),
          ...(!d.packed && f.offset.trim() ? { offset: parseNumber(f.offset) } : {}),
          ...comment(f.comment),
        })),
      };
  }
}
