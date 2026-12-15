// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { useEffect, useState } from 'react';
import { Command } from 'cmdk';
import { Binary, Bot, Braces, Bug, Download, FileCode2, FolderOpen, FunctionSquare, Gauge, GitBranch, Hash, House, Layers, ListTree, MessageSquare, Moon, PenLine, Puzzle, Search, ShieldAlert, Wrench } from 'lucide-react';
import { bytePatternError, type SearchMode } from '../lib/search';
import { call } from '../engine/client';
import type { FunctionSummary, Page } from '../engine/types';
import { useSession } from '../state/session';

interface Props {
  onClose: () => void;
  onHome: () => void;
  onOpenProgram: () => void;
  onOpenProject: () => void;
  onSettings: () => void;
  onAgent: () => void;
  onChat: () => void;
  onPlugins: () => void;
  onPatch: () => void;
  onExport: () => void;
  onSignature: () => void;
}

/** The searches the palette offers for what was typed. */
export function searchSuggestions(query: string): { mode: SearchMode; label: string }[] {
  const q = query.trim();
  if (q.length < 2) return [];
  const out: { mode: SearchMode; label: string }[] = [
    { mode: 'names', label: `Search names for “${q}”` },
    { mode: 'strings', label: `Search strings for “${q}”` },
    { mode: 'comments', label: `Search comments for “${q}”` },
    { mode: 'memory', label: `Search memory for the text “${q}”` },
  ];
  if (bytePatternError(q) === null) out.push({ mode: 'bytes', label: `Search bytes ${q}` });
  out.push({ mode: 'instructions', label: `Search instructions “${q}”` });
  return out;
}

export function CommandPalette({ onClose, onHome, onOpenProgram, onOpenProject, onSettings, onAgent, onChat, onPlugins, onPatch, onExport, onSignature }: Props) {
  const session = useSession();
  const [query, setQuery] = useState('');
  const [matches, setMatches] = useState<FunctionSummary[]>([]);

  useEffect(() => {
    if (!session.programId || query.trim().length < 2) {
      setMatches([]);
      return;
    }
    let live = true;
    const timer = setTimeout(() => {
      call<Page<FunctionSummary>>('program.functions.list', {
        programId: session.programId,
        query: query.trim(),
        limit: 40,
      }).then((page) => live && setMatches(page.items), () => undefined);
    }, 90);
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [query, session.programId]);

  function run(action: () => void) {
    onClose();
    action();
  }

  return (
    <div className="palette-backdrop" onMouseDown={onClose}>
      <Command className="palette" label="Search and commands" onMouseDown={(e) => e.stopPropagation()} loop>
        <Command.Input
          autoFocus
          value={query}
          onValueChange={setQuery}
          placeholder={session.programId ? 'Jump to a function, or type a command…' : 'Type a command…'}
          onKeyDown={(e) => e.key === 'Escape' && onClose()}
        />
        <Command.List>
          <Command.Empty>No matches.</Command.Empty>
          {matches.length > 0 && (
            <Command.Group heading="Functions">
              {matches.map((fn) => (
                <Command.Item
                  key={fn.entry}
                  value={`fn ${fn.name} ${fn.entry}`}
                  onSelect={() => run(() => session.goTo(fn.entry))}
                >
                  <FunctionSquare size={15} />
                  <span className="mono" style={{ fontSize: 12.5 }}>
                    {fn.name}
                  </span>
                  <span className="hint mono">{fn.entry}</span>
                </Command.Item>
              ))}
            </Command.Group>
          )}
          {session.programId && searchSuggestions(query).length > 0 && (
            <Command.Group heading="Search">
              {searchSuggestions(query).map((s) => (
                <Command.Item key={s.mode} value={`search ${s.mode} ${query}`} onSelect={() => run(() => session.search(s.mode, query.trim()))}>
                  <Search size={15} /> {s.label}
                </Command.Item>
              ))}
            </Command.Group>
          )}
          {session.programId && (
            <Command.Group heading="Views">
              <Command.Item onSelect={() => run(() => session.setTab('overview'))}>
                <Gauge size={15} /> Overview <span className="hint">Alt 1</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('decompile'))}>
                <Braces size={15} /> Code <span className="hint">Alt 2</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('disassembly'))}>
                <Binary size={15} /> Assembly <span className="hint">Alt 3</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('hex'))}>
                <Hash size={15} /> Bytes <span className="hint">Alt 4</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('strings'))}>
                <Hash size={15} /> Strings <span className="hint">Alt 5</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('findings'))}>
                <ShieldAlert size={15} /> Findings <span className="hint">Alt F</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('graph'))}>
                <GitBranch size={15} /> Graph <span className="hint">Alt 6</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('debug'))}>
                <Bug size={15} /> Debug <span className="hint">Alt 7</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('symbols'))}>
                <ListTree size={15} /> Symbols, imports and exports <span className="hint">Alt 8</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('search'))}>
                <Search size={15} /> Search <span className="hint">Ctrl Shift F</span>
              </Command.Item>
              <Command.Item onSelect={() => run(() => session.setTab('types'))}>
                <Layers size={15} /> Data types <span className="hint">Alt 0</span>
              </Command.Item>
            </Command.Group>
          )}
          {session.programId && (
            <Command.Group heading="Edit">
              <Command.Item onSelect={() => run(onSignature)}>
                <PenLine size={15} /> Edit function signature…
              </Command.Item>
              <Command.Item onSelect={() => run(onPatch)}>
                <Wrench size={15} /> Patch bytes or an instruction…
              </Command.Item>
              <Command.Item onSelect={() => run(onExport)}>
                <Download size={15} /> Export patched file…
              </Command.Item>
            </Command.Group>
          )}
          <Command.Group heading="Actions">
            <Command.Item onSelect={() => run(onOpenProgram)}>
              <FileCode2 size={15} /> Open a program…
            </Command.Item>
            <Command.Item onSelect={() => run(onOpenProject)}>
              <FolderOpen size={15} /> Open a project…
            </Command.Item>
            <Command.Item onSelect={() => run(onHome)}>
              <House size={15} /> Go home
            </Command.Item>
            <Command.Item onSelect={() => run(onSettings)}>
              <Moon size={15} /> Themes and layout <span className="hint">Ctrl ,</span>
            </Command.Item>
            <Command.Item onSelect={() => run(onChat)}>
              <MessageSquare size={15} /> Agent chat <span className="hint">Ctrl J</span>
            </Command.Item>
            <Command.Item onSelect={() => run(onPlugins)}>
              <Puzzle size={15} /> Plugins and scripts
            </Command.Item>
            <Command.Item onSelect={() => run(onAgent)}>
              <Bot size={15} /> Agents: connect apps and permissions
            </Command.Item>
          </Command.Group>
        </Command.List>
      </Command>
    </div>
  );
}
