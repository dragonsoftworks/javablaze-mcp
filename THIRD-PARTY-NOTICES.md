# Third-party notices

javablaze-mcp's own code is Apache-2.0 (see LICENSE). `javablaze-mcp.jar` also contains the libraries below, and the
parser code compiled into the tree-sitter native libraries in the jar. Each keeps its own licence and copyright.
Test-only libraries are not in the jar.

## Ported code

- **codegraph**: the logic in `index/ReceiverTyping.java` is ported to Java from codegraph
  (https://github.com/colbymchenry/codegraph). MIT License, Copyright (c) 2026 Colby Mchenry.

## Libraries under the Apache License 2.0

The full text is in LICENSE.

| Library | Copyright and notices | Project |
|---|---|---|
| Jackson: `tools.jackson.core` jackson-core, jackson-databind 3.1.8; `com.fasterxml.jackson.core` jackson-annotations 2.22 | Copyright 2007-, Tatu Saloranta (tatu.saloranta@iki.fi) and the Jackson contributors | https://github.com/FasterXML/jackson |
| Project Reactor: reactor-core 3.9.0-RC1 | Copyright the Reactor project contributors | https://github.com/reactor/reactor-core |
| SnakeYAML 2.5 | Copyright the SnakeYAML authors | https://bitbucket.org/snakeyaml/snakeyaml |
| JSpecify 1.0.0 | Copyright the JSpecify authors | https://jspecify.dev |

jackson-core also bundles FastDoubleParser (MIT, Werner Randelshofer) and Schubfach (MIT, Raffaello Giulietti), each
with its own licence file in the jar (`META-INF/FastDoubleParser-LICENSE`, `META-INF/Schubfach-LICENSE`).

## Libraries under the MIT License

The full text follows the list.

- **Model Context Protocol Java SDK** (mcp, mcp-core, mcp-json-jackson3 2.2.0), Copyright (c) 2025 the original
  author or authors. https://github.com/modelcontextprotocol/java-sdk
- **tree-sitter** core library (compiled into the native libraries), Copyright (c) 2018 Max Brunsfeld.
  https://github.com/tree-sitter/tree-sitter
- **tree-sitter-typescript** and **tsx** grammars, Copyright (c) 2017 Max Brunsfeld.
  https://github.com/tree-sitter/tree-sitter-typescript
- **tree-sitter-html** grammar, Copyright (c) 2014 Max Brunsfeld. https://github.com/tree-sitter/tree-sitter-html
- **java-tree-sitter bindings** (`io.github.bonede` tree-sitter and the grammar packages, which carry the native
  libraries), Copyright (c) 2018-2023 Wang Liang. https://github.com/bonede/tree-sitter-ng
- **SLF4J** (slf4j-api, slf4j-nop 2.0.16), Copyright (c) 2004-2022 QOS.ch Sarl (Switzerland). https://www.slf4j.org
- **codegraph** (ported code above), Copyright (c) 2026 Colby Mchenry.

```
MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Eclipse Compiler for Java (ECJ)

- Module: `org.eclipse.jdt:ecj` 3.42.0
- Licence: Eclipse Public License 2.0 (EPL-2.0), https://www.eclipse.org/legal/epl-2.0/
- Copyright: Eclipse Foundation and contributors
- Source: https://github.com/eclipse-jdt/eclipse.jdt.core

The `org/eclipse/**` classes in the jar are ECJ's, unmodified, under the EPL-2.0. Their source is available from the
project above.

## Libraries under MIT-0

- **Reactive Streams** (reactive-streams 1.0.4), MIT-0 (no attribution required), https://www.reactive-streams.org
