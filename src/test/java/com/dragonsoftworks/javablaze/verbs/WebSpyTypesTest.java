package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The spies of jasmine, jest and vitest stand for the type they mock. */
class WebSpyTypesTest {

    private static final String SERVICE =
            """
            import { inject } from '@angular/core';
            import { HttpClient } from '@angular/common/http';
            export class OrderService {
              private http = inject(HttpClient);
              list() { return this.http.get<string[]>('/api/orders'); }
            }
            """;

    @Test
    void spyTypesKeepTheServiceMembers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(root, "web/src/a.ts", SERVICE);
        Fixtures.write(
                root,
                "web/src/a.spec.ts",
                """
                import { of } from 'rxjs';
                import type { Mocked } from 'vitest';
                import { OrderService } from './a';
                describe('page', () => {
                  let service: jasmine.SpyObj<OrderService>;
                  let jested: jest.Mocked<OrderService>;
                  let mocked: Mocked<OrderService>;
                  beforeEach(() => { service = jasmine.createSpyObj('OrderService', ['list']); });
                  it('jasmine', () => {
                    service.list.and.returnValue(of([]));
                    expect(service.list).toHaveBeenCalled();
                  });
                  it('jest', () => { jested.list.mockReturnValue(of([])); });
                  it('vitest', () => { mocked.list.mockReturnValue(of([])); });
                });
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(10, 11, 13, 14), lines(g, "OrderService.list", "a.spec.ts"));
        String tests = g.answer("tests OrderService.list");
        assertTrue(tests.contains("web/src/a.spec.ts:10"), tests);
    }

    @Test
    void spyCallsAndCastsGiveTheServiceType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(root, "web/src/a.ts", SERVICE);
        Fixtures.write(
                root,
                "web/src/use.spec.ts",
                """
                import { vi } from 'vitest';
                import { TestBed } from '@angular/core/testing';
                import { OrderService } from './a';
                describe('other', () => {
                  it('creates', () => {
                    const made = jasmine.createSpyObj<OrderService>('OrderService', ['list']);
                    made.list.mockReturnValue([]);
                    const original = TestBed.inject(OrderService);
                    const called = vi.mocked(original);
                    called.list.mockReturnValue([]);
                    const cast = TestBed.inject(OrderService) as jasmine.SpyObj<OrderService>;
                    cast.list.mockReturnValue([]);
                  });
                });
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(7, 10, 12), lines(g, "OrderService.list", "use.spec.ts"));
    }

    @Test
    void aSpyOnAMethodNamesTheMethod(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/src/a.ts", SERVICE + "export class Other { list() {} }");
        Fixtures.write(
                root,
                "web/src/on.spec.ts",
                """
                import { TestBed } from '@angular/core/testing';
                import { OrderService, Other } from './a';
                it('spies', () => {
                  const service = TestBed.inject(OrderService);
                  spyOn(service, 'list');
                  vi.spyOn(service, 'list');
                  jest.spyOn(OrderService.prototype, 'list');
                  vi.spyOn(new Other(), 'list');
                  vi.spyOn(service, 'other', 'list');
                  watch(service, 'list');
                });
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(5, 6, 7), lines(g, "OrderService.list", "on.spec.ts"));
        assertEquals(Set.of(8), lines(g, "Other.list", "on.spec.ts"));
    }

    private static Set<Integer> lines(Grammar g, String member, String file) {
        Set<Integer> out = new TreeSet<>();
        for (String row : FlatRows.of(g.answer("used_by " + member)).split("\n")) {
            if (row.strip().startsWith("target")) {
                continue;
            }
            if (row.contains(file + ":")) {
                Matcher line = Pattern.compile(":(\\d+)").matcher(row);
                while (line.find()) {
                    out.add(Integer.parseInt(line.group(1)));
                }
            }
        }
        return out;
    }
}
