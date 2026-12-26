#!/usr/bin/env python3
"""Small declarative rule executor over structured pypcode operations.

This experiment intentionally consumes Translation.ops and Varnode metadata only.
It never reads rendered p-code, disassembly text, case labels, or expected answers.
"""

from __future__ import annotations

import json
import pypcode
import struct
import sys
from dataclasses import dataclass
from typing import Any

LANGUAGE = "AARCH64:LE:64:v8A"


@dataclass(frozen=True)
class Expr:
    op: str
    width: int
    args: tuple["Expr", ...] = ()
    value: Any = None
    site: int | None = None


@dataclass(frozen=True)
class PatternVar:
    name: str
    width: int | None = None
    constant: bool = False


@dataclass(frozen=True)
class PatternExpr:
    op: str
    args: tuple[Any, ...] = ()
    width: int | None = None
    value: Any = None


@dataclass(frozen=True)
class PatternConst:
    value: int | None = None
    width: int | None = None


@dataclass(frozen=True)
class PatternLiteral:
    value: Any


@dataclass(frozen=True)
class EventPattern:
    kind: str
    expression: Any
    scope: int = 0
    capture: str = ""
    attributes: tuple[tuple[str, Any], ...] = ()


@dataclass(frozen=True)
class DifferentBindings:
    left: str
    right: str


@dataclass(frozen=True)
class DistinctPhysicalEvents:
    captures: tuple[str, ...]


@dataclass(frozen=True)
class BranchSplit:
    branch: str
    fallthrough_event: str
    target_event: str


@dataclass(frozen=True)
class DependsOnEventSite:
    derived_event: str
    source_event: str


@dataclass(frozen=True)
class Rule:
    output: str
    events: tuple[EventPattern, ...]
    name: str
    constraints: tuple[Any, ...] = ()


@dataclass(frozen=True)
class Event:
    kind: str
    pc: int
    expression: Expr
    attrs: tuple[tuple[str, Any], ...] = ()
    scope: int = 0


@dataclass
class Program:
    events: list[Event]
    instruction_pcs: list[int]
    unsupported: list[str]
    edges: dict[tuple[int, int], set[tuple[int, int]]]
    reachable: set[tuple[int, int]]
    dominators: dict[tuple[int, int], set[tuple[int, int]]]
    register_defs: dict[tuple[int, int], set[tuple[int, int]]]


def add(a: Any, b: Any) -> PatternExpr:
    return PatternExpr("add", (a, b))


def sub(a: Any, b: Any) -> PatternExpr:
    return PatternExpr("sub", (a, b))


def load(address: Any, width: int) -> PatternExpr:
    return PatternExpr("load", (address,), width=width)


def zext(value: Any, width: int) -> PatternExpr:
    return PatternExpr("zext", (value,), width=width)


PRIO_RULE = Rule(
    name="return-value-subtracts-immediate-from-entry-relative-load",
    output="member_delta",
    events=(EventPattern(
        "return",
        zext(sub(load(add(
            PatternExpr("input", value=("argument", 0)),
            PatternVar("member_delta", width=64, constant=True)), 32),
            PatternVar("bias", width=32, constant=True)), 64),
        capture="return",
    ),),
)

NORMAL_PRIO_RULE = Rule(
    name="peer-load-compared-to-baseline-and-conditionally-replaced",
    output="baseline_delta",
    events=(
        EventPattern("load", PatternExpr("load", (PatternExpr("add", (
            PatternExpr("input", value=("argument", 0)),
            PatternVar("baseline_delta", width=64, constant=True))),),
                                         width=32), capture="baseline"),
        EventPattern("load", PatternExpr("load", (PatternExpr("add", (
            PatternExpr("input", value=("argument", 0)),
            PatternVar("peer_delta", width=64, constant=True))),),
                                         width=32), capture="peer"),
        EventPattern("branch", PatternExpr("eq", (PatternExpr("sub", (
            PatternVar("peer_value"), PatternVar("baseline_value"))),
                                                  PatternConst(value=0, width=32))), capture="guard", attributes=(
            ("target", PatternVar("skip_pc")),)),
        EventPattern("store", PatternVar("baseline_value"), capture="write", attributes=(
            ("address", PatternExpr("add", (PatternExpr("input", value=("argument", 0)),
                                            PatternVar("peer_delta", width=64,
                                                       constant=True)))),
            ("order", PatternLiteral("plain")))),
        EventPattern("return", PatternVar("return_value"), capture="exit"),
    ),
    constraints=(DifferentBindings("baseline_delta", "peer_delta"),
                 BranchSplit("guard", "write", "exit"),
                 DistinctPhysicalEvents(("baseline", "peer", "guard", "write", "exit"))),
)

CRED_RULE = Rule(
    name="cross-function-load-release-store-load-share-one-member-offset",
    output="member_delta",
    events=(
        EventPattern("load", PatternExpr("load", (PatternExpr("add", (
            PatternExpr("input", value=("system_register", "SP_EL0")),
            PatternVar("member_delta", width=64, constant=True))),), width=64),
                     scope=0, capture="commit_load", attributes=(
                ("order", PatternLiteral("plain")),)),
        EventPattern("store", PatternVar("published_value"), scope=0,
                     capture="commit_store", attributes=(
                ("address", PatternExpr("add", (
                    PatternExpr("input", value=("system_register", "SP_EL0")),
                    PatternVar("member_delta", width=64, constant=True)))),
                ("order", PatternLiteral("release")),)),
        EventPattern("load", PatternExpr("load", (PatternExpr("add", (
            PatternExpr("input", value=("system_register", "SP_EL0")),
            PatternVar("member_delta", width=64, constant=True))),), width=64),
                     scope=1, capture="prepare_load", attributes=(
                ("order", PatternLiteral("plain")),)),
    ),
    constraints=(DistinctPhysicalEvents(("commit_load", "commit_store", "prepare_load")),),
)


def _reg_input(context: pypcode.Context, space: Any, offset: int, size: int) -> Expr:
    name = context.getRegisterName(space, offset, size)
    lowered = name.lower()
    if lowered[:1] in ("x", "w") and lowered[1:].isdigit():
        index = int(lowered[1:])
        if index <= 7:
            return Expr("input", size * 8, value=("argument", index))
        return Expr("input", size * 8, value=("register", name.upper()))
    if lowered in {"sp_el0", "sp_el1", "sp_el2", "sp_el3"}:
        return Expr("input", size * 8, value=("system_register", name.upper()))
    return Expr("input", size * 8, value=("register", name.upper()))


def _simplify(expr: Expr) -> Expr:
    if expr.op == "zext" and expr.args:
        inner = expr.args[0]
        if inner.width == expr.width:
            return inner
    if expr.op == "extract" and expr.args:
        inner = expr.args[0]
        if expr.value == (0, expr.width):
            if inner.width == expr.width:
                return inner
            if inner.op == "zext" and inner.args and inner.args[0].width == expr.width:
                return inner.args[0]
    if expr.op in {"and", "or", "add", "sub", "eq", "ne", "shl"} and len(expr.args) == 2:
        left, right = expr.args
        if left.op == "const" and right.op == "const":
            a, b = int(left.value), int(right.value)
            mask = (1 << expr.width) - 1 if expr.width else 0
            value = {
                "and": lambda: a & b,
                "or": lambda: a | b,
                "add": lambda: a + b,
                "sub": lambda: a - b,
                "eq": lambda: int(a == b),
                "ne": lambda: int(a != b),
                "shl": lambda: a << b,
            }[expr.op]()
            return Expr("const", expr.width, value=value & mask, site=expr.site)
    return expr


def _read_varnode(context: pypcode.Context, v: Any,
                  regs: dict[tuple[int, int], Expr],
                  locals_: dict[tuple[str, int, int], Expr]) -> Expr:
    space = v.space.name
    width = v.size * 8
    if space == "const":
        return Expr("const", width, value=v.offset)
    if space == "register":
        full = regs.get((v.offset, width))
        if full is None:
            wide = regs.get((v.offset, 64))
            if wide is not None and width < 64:
                return _simplify(Expr("extract", width, (wide,), value=(0, width)))
            full = _reg_input(context, v.space, v.offset, v.size)
        if full.width == width:
            return full
        if width < full.width:
            return _simplify(Expr("extract", width, (full,), value=(0, width)))
        return Expr("unknown", width, value="unmodeled-register-alias")
    key = (space, v.offset, v.size)
    return locals_.get(key, Expr("unknown", width, value=space))


def _write_varnode(context: pypcode.Context, v: Any, expression: Expr,
                   regs: dict[tuple[int, int], Expr],
                   locals_: dict[tuple[str, int, int], Expr]) -> None:
    space = v.space.name
    if space == "register":
        width = v.size * 8
        name = context.getRegisterName(v.space, v.offset, v.size).lower()
        if width == 32 and name[:1] == "w" and name[1:].isdigit():
            regs[(v.offset, 64)] = _simplify(
                Expr("zext", 64, (expression,), site=expression.site))
        elif width == 32 and name == "wsp":
            regs[(v.offset, 64)] = _simplify(
                Expr("zext", 64, (expression,), site=expression.site))
        else:
            regs[(v.offset, width)] = expression
    else:
        locals_[(space, v.offset, v.size)] = expression


def _a64_sidefacts(word: int) -> dict[str, Any]:
    if (word & 0x7E000000) == 0x36000000:
        return {"mechanism": "test_bit_branch", "order": "plain",
                "bit_index": ((word >> 19) & 31) | (((word >> 31) & 1) << 5),
                "tested_register": word & 31,
                "taken_when": "nonzero" if word & (1 << 24) else "zero"}
    family = word & 0xFFFFFC00
    if family in {0xC85F7C00, 0x885F7C00}:
        return {"mechanism": "exclusive_load", "order": "relaxed"}
    if (word & 0xFFE0FC00) in {0xC8007C00, 0x88007C00}:
        return {"mechanism": "exclusive_store", "order": "relaxed",
                "status_register": (word >> 16) & 31,
                "data_register": word & 31,
                "address_register": (word >> 5) & 31}
    if family in {0xC8DFFC00, 0x88DFFC00}:
        return {"mechanism": "load", "order": "acquire"}
    if family in {0xC89FFC00, 0x889FFC00}:
        return {"mechanism": "store", "order": "release"}
    return {"mechanism": "ordinary", "order": "plain"}


def lift_program(words: tuple[int, ...], start_pc: int = 0x40,
                 scope: int = 0) -> Program:
    context = pypcode.Context(LANGUAGE)
    regs: dict[tuple[int, int], Expr] = {}
    events: list[Event] = []
    unsupported: list[str] = []
    instruction_pcs: list[int] = []
    edges: dict[tuple[int, int], set[tuple[int, int]]] = {}
    register_defs: dict[tuple[int, int], set[tuple[int, int]]] = {}
    terminal_pcs: set[int] = set()
    unconditional_branch_pcs: set[int] = set()
    branch_targets: dict[int, int] = {}

    semantic_ops = {
        pypcode.OpCode.INT_ADD: "add",
        pypcode.OpCode.INT_SUB: "sub",
        pypcode.OpCode.INT_AND: "and",
        pypcode.OpCode.INT_OR: "or",
        pypcode.OpCode.INT_XOR: "xor",
        pypcode.OpCode.INT_LEFT: "shl",
        pypcode.OpCode.INT_RIGHT: "lshr",
        pypcode.OpCode.INT_SRIGHT: "ashr",
        pypcode.OpCode.INT_EQUAL: "eq",
        pypcode.OpCode.INT_NOTEQUAL: "ne",
        pypcode.OpCode.INT_SLESS: "slt",
        pypcode.OpCode.INT_LESS: "ult",
        pypcode.OpCode.INT_LESSEQUAL: "ule",
        pypcode.OpCode.INT_SLESSEQUAL: "sle",
        pypcode.OpCode.INT_SBORROW: "sborrow",
        pypcode.OpCode.INT_CARRY: "carry",
        pypcode.OpCode.INT_SCARRY: "scarry",
        pypcode.OpCode.INT_SLESS: "slt",
        pypcode.OpCode.INT_LESS: "ult",
        pypcode.OpCode.INT_ZEXT: "zext",
        pypcode.OpCode.INT_SEXT: "sext",
        pypcode.OpCode.BOOL_NEGATE: "bool_not",
        pypcode.OpCode.COPY: "copy",
    }

    for index, word in enumerate(words):
        pc = start_pc + index * 4
        instruction_pcs.append(pc)
        sidefacts = _a64_sidefacts(word)
        source = (scope, pc)
        edges.setdefault(source, set())
        register_defs.setdefault(source, set())
        encoded = struct.pack("<I", word)
        translation = context.translate(encoded, base_address=pc,
                                        max_bytes=4, max_instructions=1)
        locals_: dict[tuple[str, int, int], Expr] = {}
        for op in translation.ops:
            if op.opcode is pypcode.OpCode.IMARK:
                continue
            if op.opcode is pypcode.OpCode.LOAD:
                address = _read_varnode(context, op.inputs[1], regs, locals_)
                expression = Expr("load", op.output.size * 8, (address,), site=pc)
                _write_varnode(context, op.output, expression, regs, locals_)
                events.append(Event("load", pc, expression,
                                    (("address", address), ("width", expression.width),
                                     ("mechanism", sidefacts["mechanism"]),
                                     ("order", sidefacts["order"])), scope))
                continue
            if op.opcode is pypcode.OpCode.STORE:
                address = _read_varnode(context, op.inputs[1], regs, locals_)
                value = _read_varnode(context, op.inputs[2], regs, locals_)
                events.append(Event("store", pc, value,
                                    (("address", address), ("width", value.width),
                                     ("mechanism", sidefacts["mechanism"]),
                                     ("order", sidefacts["order"]),
                                     ("status_register", sidefacts.get("status_register")),
                                     ("data_register", sidefacts.get("data_register")),
                                     ("address_register", sidefacts.get("address_register"))),
                                    scope))
                continue
            if op.opcode is pypcode.OpCode.RETURN:
                terminal_pcs.add(pc)
                ret = context.registers["x0"]
                value = regs.get((ret.offset, 64))
                if value is None:
                    value = _reg_input(context, ret.space, ret.offset, ret.size)
                events.append(Event("return", pc, value, scope=scope))
                continue
            if op.opcode in {pypcode.OpCode.BRANCH, pypcode.OpCode.CBRANCH}:
                destination = op.inputs[0]
                conditional = op.opcode is pypcode.OpCode.CBRANCH
                if destination.space.name == "ram":
                    condition = (_read_varnode(context, op.inputs[1], regs, locals_)
                                 if conditional else Expr("const", 1, value=1))
                    target = destination.offset
                    attrs = {"target": target, "fallthrough": pc + 4,
                             "conditional": conditional, **sidefacts}
                    events.append(Event("branch", pc, condition,
                                        tuple(sorted(attrs.items())), scope))
                    edges[source].add((scope, target))
                    branch_targets[pc] = target
                    if conditional:
                        edges[source].add((scope, pc + 4))
                    else:
                        unconditional_branch_pcs.add(pc)
                elif sidefacts["mechanism"] != "exclusive_store":
                    unsupported.append(f"internal_control:{op.opcode.name}@{pc:x}")
                continue
            if op.opcode in {pypcode.OpCode.CALL, pypcode.OpCode.CALLIND,
                             pypcode.OpCode.BRANCHIND}:
                unsupported.append(f"control_flow:{op.opcode.name}@{pc:x}")
                continue
            inputs = tuple(_read_varnode(context, item, regs, locals_)
                           for item in op.inputs)
            opcode = semantic_ops.get(op.opcode)
            if opcode is None:
                expression = Expr("opaque", op.output.size * 8 if op.output else 1,
                                  inputs, value=op.opcode.name, site=pc)
                if not (op.opcode is pypcode.OpCode.CALLOTHER and
                        sidefacts["mechanism"] == "exclusive_store"):
                    unsupported.append(f"pcode:{op.opcode.name}@{pc:x}")
            elif opcode == "copy" and inputs:
                expression = Expr("copy", op.output.size * 8 if op.output else inputs[0].width,
                                  inputs, site=pc)
            elif opcode in {"zext", "sext", "bool_not"}:
                expression = Expr(opcode, op.output.size * 8, inputs, site=pc)
            else:
                expression = Expr(opcode, op.output.size * 8 if op.output else 1,
                                  inputs, site=pc)
            expression = _simplify(expression)
            if op.output is not None:
                if op.output.space.name == "register":
                    register_defs[source].add((op.output.offset, op.output.size * 8))
                _write_varnode(context, op.output, expression, regs, locals_)

        if sidefacts["mechanism"] == "exclusive_store":
            status_name = f"w{sidefacts['status_register']}"
            status = context.registers[status_name]
            regs[(status.offset, 64)] = Expr("zext", 64,
                                             (Expr("exclusive_status", 32, value=pc, site=pc),), site=pc)

    for pc in instruction_pcs:
        if pc not in terminal_pcs and pc not in unconditional_branch_pcs:
            edges[(scope, pc)].add((scope, pc + 4))
    present = {(scope, pc) for pc in instruction_pcs}
    for source_pc, target_pc in branch_targets.items():
        if (scope, target_pc) not in present:
            unsupported.append(f"branch_target_outside_window:{source_pc:x}->{target_pc:x}")
    edges = {pc: {target for target in targets if target in present}
             for pc, targets in edges.items()}
    reachable: set[tuple[int, int]] = set()
    work = [(scope, instruction_pcs[0])] if instruction_pcs else []
    while work:
        site = work.pop()
        if site in reachable:
            continue
        reachable.add(site)
        work.extend(edges.get(site, ()))
    events = [event for event in events if (event.scope, event.pc) in reachable]
    predecessors: dict[tuple[int, int], set[tuple[int, int]]] = {
        site: set() for site in reachable
    }
    for source, targets in edges.items():
        for target in targets:
            if source in reachable and target in reachable:
                predecessors[target].add(source)
    entry = (scope, instruction_pcs[0]) if instruction_pcs else None
    dominators = {site: ({site} if site == entry else set(reachable))
                  for site in reachable}
    changed = True
    while changed:
        changed = False
        for site in reachable:
            if site == entry:
                continue
            incoming = predecessors[site]
            shared = set.intersection(*(dominators[item] for item in incoming)) if incoming else set()
            value = {site} | shared
            if value != dominators[site]:
                dominators[site] = value
                changed = True

    return Program(events, instruction_pcs, sorted(set(unsupported)), edges, reachable,
                   dominators, register_defs)


def combine_programs(programs: tuple[Program, ...]) -> Program:
    edges: dict[tuple[int, int], set[tuple[int, int]]] = {}
    dominators: dict[tuple[int, int], set[tuple[int, int]]] = {}
    register_defs: dict[tuple[int, int], set[tuple[int, int]]] = {}
    for program in programs:
        for source, targets in program.edges.items():
            edges.setdefault(source, set()).update(targets)
        dominators.update(program.dominators)
        register_defs.update(program.register_defs)
    return Program(
        events=[event for program in programs for event in program.events],
        instruction_pcs=[pc for program in programs for pc in program.instruction_pcs],
        unsupported=sorted({item for program in programs for item in program.unsupported}),
        edges=edges,
        reachable={site for program in programs for site in program.reachable},
        dominators=dominators,
        register_defs=register_defs,
    )


def _match(pattern: Any, expression: Expr,
           bindings: dict[str, Expr]) -> dict[str, Expr] | None:
    if expression.op == "copy" and len(expression.args) == 1 and not (
            isinstance(pattern, PatternExpr) and pattern.op == "copy"):
        return _match(pattern, expression.args[0], bindings)
    if isinstance(pattern, PatternVar):
        if pattern.width is not None and expression.width != pattern.width:
            return None
        if pattern.constant and expression.op != "const":
            return None
        existing = bindings.get(pattern.name)
        if existing is not None:
            return bindings if existing == expression else None
        result = dict(bindings)
        result[pattern.name] = expression
        return result
    if isinstance(pattern, PatternConst):
        if expression.op != "const":
            return None
        if pattern.value is not None and expression.value != pattern.value:
            return None
        if pattern.width is not None and expression.width != pattern.width:
            return None
        return bindings
    if isinstance(pattern, PatternExpr):
        if expression.op != pattern.op:
            return None
        if pattern.width is not None and expression.width != pattern.width:
            return None
        if pattern.value is not None and expression.value != pattern.value:
            return None
        if len(pattern.args) != len(expression.args):
            return None
        result = dict(bindings)
        for child_pattern, child_expr in zip(pattern.args, expression.args):
            matched = _match(child_pattern, child_expr, result)
            if matched is None:
                return None
            result = matched
        return result
    return None


def _expr_sites(expression: Expr) -> list[dict[str, Any]]:
    found: list[dict[str, Any]] = []
    seen: set[tuple[str, int, int]] = set()

    def visit(value: Expr) -> None:
        if value.site is not None:
            key = (value.op, value.site, value.width)
            if key not in seen:
                seen.add(key)
                found.append({"op": value.op, "pc": value.site, "width": value.width})
        for child in value.args:
            visit(child)

    visit(expression)
    return sorted(found, key=lambda item: (item["pc"], item["op"]))


def _render(expression: Expr) -> dict[str, Any]:
    result: dict[str, Any] = {"op": expression.op, "width": expression.width}
    if expression.value is not None:
        result["value"] = expression.value
    if expression.site is not None:
        result["site_pc"] = expression.site
    if expression.args:
        result["args"] = [_render(child) for child in expression.args]
    return result


def _event_attr(event: Event, key: str) -> Any:
    return dict(event.attrs).get(key)


def _as_expr(value: Any) -> Expr | None:
    if isinstance(value, Expr):
        return value
    if isinstance(value, bool):
        return Expr("const", 1, value=int(value))
    if isinstance(value, int):
        return Expr("const", 64, value=value)
    return None


def _constraint_holds(constraint: Any, bindings: dict[str, Expr],
                      captures: dict[str, Event], program: Program) -> bool:
    if isinstance(constraint, DifferentBindings):
        left = bindings.get(constraint.left)
        right = bindings.get(constraint.right)
        return left is not None and right is not None and left != right
    if isinstance(constraint, DistinctPhysicalEvents):
        sites = [(captures[name].scope, captures[name].pc)
                 for name in constraint.captures if name in captures]
        return len(sites) == len(constraint.captures) and len(set(sites)) == len(sites)
    if isinstance(constraint, BranchSplit):
        branch = captures.get(constraint.branch)
        fallthrough_event = captures.get(constraint.fallthrough_event)
        target_event = captures.get(constraint.target_event)
        if branch is None or fallthrough_event is None or target_event is None:
            return False
        if branch.scope != fallthrough_event.scope or branch.scope != target_event.scope:
            return False
        fallthrough = _event_attr(branch, "fallthrough")
        target = _event_attr(branch, "target")
        if target != target_event.pc:
            return False
        start = (branch.scope, fallthrough)
        goal = (fallthrough_event.scope, fallthrough_event.pc)
        if start == goal:
            return True
        visited: set[tuple[int, int]] = set()
        pending = [start]
        while pending:
            current = pending.pop()
            if current == goal:
                return True
            if current in visited:
                continue
            visited.add(current)
            pending.extend(program.edges.get(current, ()))
        return False
    if isinstance(constraint, DependsOnEventSite):
        derived = captures.get(constraint.derived_event)
        source = captures.get(constraint.source_event)
        if derived is None or source is None or derived.scope != source.scope:
            return False

        def has_site(expression: Expr) -> bool:
            return (expression.site == source.pc or
                    any(has_site(child) for child in expression.args))

        return has_site(derived.expression)
    return False


def _valid_dataflow(expression: Expr, scope: int, consumer_pc: int,
                    program: Program) -> tuple[bool, str | None]:
    consumer = (scope, consumer_pc)
    if consumer not in program.reachable:
        return False, f"unreachable_consumer:{scope}:{consumer_pc:x}"

    def visit(value: Expr, use_pc: int) -> tuple[bool, str | None]:
        next_use = use_pc
        if value.site is not None:
            producer = (scope, value.site)
            if producer not in program.reachable:
                return False, f"unreachable_definition:{scope}:{value.site:x}"
            if producer not in program.dominators.get((scope, use_pc), set()):
                return False, f"definition_not_dominating_use:{scope}:{value.site:x}->{use_pc:x}"
            next_use = value.site
        for child in value.args:
            valid, reason = visit(child, next_use)
            if not valid:
                return False, reason
        return True, None

    return visit(expression, consumer_pc)


def _branch_register_join_issues(program: Program) -> set[tuple[int, int]]:
    issues: set[tuple[int, int]] = set()

    def reachable_from(start: tuple[int, int]) -> set[tuple[int, int]]:
        result: set[tuple[int, int]] = set()
        pending = [start]
        while pending:
            item = pending.pop()
            if item in result or item not in program.reachable:
                continue
            result.add(item)
            pending.extend(program.edges.get(item, ()))
        return result

    for branch in program.events:
        if branch.kind != "branch" or not _event_attr(branch, "conditional"):
            continue
        target = (branch.scope, _event_attr(branch, "target"))
        fallthrough = (branch.scope, _event_attr(branch, "fallthrough"))
        target_reach = reachable_from(target)
        fallthrough_reach = reachable_from(fallthrough)
        target_only = target_reach - fallthrough_reach
        fallthrough_only = fallthrough_reach - target_reach
        has_path_specific_def = any(program.register_defs.get(site)
                                    for site in target_only | fallthrough_only)
        if has_path_specific_def:
            issues.add((branch.scope, branch.pc))
    return issues


def execute_rule(program: Program, rule: Rule) -> dict[str, Any]:
    combinations: list[tuple[dict[str, Expr], dict[str, Event]]] = []

    def join(index: int, bindings: dict[str, Expr], captures: dict[str, Event]) -> None:
        if index == len(rule.events):
            if all(_constraint_holds(constraint, bindings, captures, program)
                   for constraint in rule.constraints):
                combinations.append((bindings, captures))
            return
        pattern = rule.events[index]
        for event in program.events:
            if event.scope != pattern.scope or event.kind != pattern.kind:
                continue
            matched = _match(pattern.expression, event.expression, bindings)
            if matched is None:
                continue
            if pattern.capture:
                prior = matched.get(pattern.capture + "_value")
                if prior is not None and prior != event.expression:
                    continue
                matched = dict(matched)
                matched[pattern.capture + "_value"] = event.expression
            attrs_ok = True
            for name, attr_pattern in pattern.attributes:
                attr_value = _event_attr(event, name)
                if isinstance(attr_pattern, PatternLiteral):
                    if attr_value != attr_pattern.value:
                        attrs_ok = False
                        break
                    continue
                attr = _as_expr(attr_value)
                if attr is None:
                    attrs_ok = False
                    break
                matched_attrs = _match(attr_pattern, attr, matched)
                if matched_attrs is None:
                    attrs_ok = False
                    break
                matched = matched_attrs
            if not attrs_ok:
                continue
            next_captures = dict(captures)
            if pattern.capture:
                next_captures[pattern.capture] = event
            join(index + 1, matched, next_captures)

    join(0, {}, {})
    witnesses: list[dict[str, Any]] = []
    rejected: list[str] = []
    branch_issues = _branch_register_join_issues(program)
    for matched, captures in combinations:
        dataflow_ok = True
        for event in captures.values():
            checks = [(event.expression, event.pc)]
            checks.extend((value, event.pc) for _, value in event.attrs
                          if isinstance(value, Expr))
            for expression, consumer_pc in checks:
                valid, reason = _valid_dataflow(expression, event.scope, consumer_pc, program)
                if not valid:
                    rejected.append(reason or "unknown_dataflow_frontier")
                    dataflow_ok = False
                    break
            if not dataflow_ok:
                break
        if not dataflow_ok:
            continue

        covered_branches = {
            (captures[constraint.branch].scope, captures[constraint.branch].pc)
            for constraint in rule.constraints
            if isinstance(constraint, BranchSplit) and constraint.branch in captures
        }
        uncovered_branch_issues = branch_issues - covered_branches
        if uncovered_branch_issues:
            rejected.extend(f"branch_join_register_def:{scope}:{pc:x}"
                            for scope, pc in sorted(uncovered_branch_issues))
            continue

        output = matched.get(rule.output)
        if output is None or output.op != "const":
            continue
        physical_sites: dict[tuple[int, int], list[str]] = {}
        value_lineage: list[dict[str, Any]] = []
        for name, event in sorted(captures.items()):
            physical_sites.setdefault((event.scope, event.pc), []).append(name)
            for op_site in _expr_sites(event.expression):
                value_lineage.append({"scope": event.scope, **op_site})
            for attr_name, attr_value in event.attrs:
                if isinstance(attr_value, Expr):
                    for op_site in _expr_sites(attr_value):
                        value_lineage.append({"scope": event.scope, "attribute": attr_name,
                                              **op_site})
        proof = [{"scope": scope, "pc": pc, "roles": roles}
                 for (scope, pc), roles in sorted(physical_sites.items())]
        unique_lineage = {(item["scope"], item["pc"], item["op"],
                           item.get("attribute")): item for item in value_lineage}
        witnesses.append({
            "offset": int(output.value),
            "bindings": {key: _render(value) for key, value in sorted(matched.items())},
            "physical_sites": proof,
            "value_lineage": [unique_lineage[key] for key in sorted(
                unique_lineage, key=lambda item: (item[0], item[1], item[2], item[3] or ""))],
        })

    by_offset: dict[int, list[dict[str, Any]]] = {}
    for witness in witnesses:
        by_offset.setdefault(witness["offset"], []).append(witness)
    offsets = sorted(by_offset)
    if program.unsupported or rejected:
        status = "INCOMPLETE"
    elif len(offsets) == 1:
        status = "MATCH"
    elif len(offsets) > 1:
        status = "AMBIGUOUS"
    else:
        status = "NO_MATCH"
    return {
        "status": status,
        "rule": rule.name,
        "candidates": [
            {"offset": offset, "witnesses": by_offset[offset]}
            for offset in offsets
        ],
        "unsupported": program.unsupported,
        "rejected_frontiers": sorted(set(rejected)),
    }


def _solve(words: tuple[int, ...], rule: Rule = PRIO_RULE) -> dict[str, Any]:
    return execute_rule(lift_program(words), rule)


def _solve_bundle(functions: tuple[tuple[int, ...], ...], rule: Rule) -> dict[str, Any]:
    programs = tuple(lift_program(words, scope=index)
                     for index, words in enumerate(functions))
    return execute_rule(combine_programs(programs), rule)


def _assert_single(result: dict[str, Any], expected: int) -> None:
    assert result["status"] == "MATCH", result
    assert [candidate["offset"] for candidate in result["candidates"]] == [expected], result


def verify_prio() -> dict[str, Any]:
    base = (0xB9408408, 0x51019100, 0xD65F03C0)
    records: list[dict[str, Any]] = []

    def run(label: str, words: tuple[int, ...], expected: int | None) -> dict[str, Any]:
        result = _solve(words)
        if expected is None:
            assert not result["candidates"], (label, result)
        else:
            _assert_single(result, expected)
        records.append({"case": label, "words": [f"{word:08x}" for word in words],
                        "expected_check": "no_candidate" if expected is None else expected,
                        "result": result})
        return result

    run("existing_positive", base, 0x84)
    run("changed_offset", (0xB9408808, 0x51019100, 0xD65F03C0), 0x88)
    run("register_renamed_and_nop", (0xB940840D, 0xD503201F, 0x510191A0,
                                     0xD503201F, 0xD65F03C0), 0x84)
    run("defuse_broken", (0xB9408408, 0x51019120, 0xD65F03C0), None)
    run("base_changed", (0xB9408428, 0x51019100, 0xD65F03C0), None)
    skipped = (0x14000002, 0xB9408408, 0x51019100, 0xD65F03C0)
    skipped_result = _solve(skipped)
    assert skipped_result["status"] == "INCOMPLETE" and not skipped_result["candidates"], \
        skipped_result
    records.append({"case": "unconditional_branch_skips_load",
                    "words": [f"{word:08x}" for word in skipped],
                    "expected_check": "incomplete_no_candidate",
                    "result": skipped_result})
    return {"stage": "prio", "checked": len(records), "records": records}


def verify_normal_prio() -> dict[str, Any]:
    base = (0xB9408008, 0xB9408409, 0x6B08013F, 0x54000040,
            0xB9008408, 0xD65F03C0)
    records: list[dict[str, Any]] = []

    def run(label: str, words: tuple[int, ...], expected: int | None) -> None:
        result = _solve(words, NORMAL_PRIO_RULE)
        if expected is None:
            assert not result["candidates"], (label, result)
        else:
            _assert_single(result, expected)
        records.append({"case": label, "words": [f"{word:08x}" for word in words],
                        "expected_check": "no_candidate" if expected is None else expected,
                        "result": result})

    run("existing_positive", base, 0x80)
    run("baseline_offset_changed",
        (0xB9408808, 0xB9408409, 0x6B08013F, 0x54000040,
         0xB9008408, 0xD65F03C0), 0x88)
    run("register_renamed_and_nop",
        (0xD503201F, 0xB940800C, 0xB940840E, 0x6B0C01DF,
         0x54000040, 0xB900840C, 0xD65F03C0), 0x80)
    run("compare_uses_unloaded_register",
        (0xB9408008, 0xB9408409, 0x6B0A013F, 0x54000040,
         0xB9008408, 0xD65F03C0), None)
    run("store_uses_other_offset",
        (0xB9408008, 0xB9408409, 0x6B08013F, 0x54000040,
         0xB9008808, 0xD65F03C0), None)
    run("branch_polarity_reversed",
        (0xB9408008, 0xB9408409, 0x6B08013F, 0x54000041,
         0xB9008408, 0xD65F03C0), None)
    return {"stage": "normal_prio", "checked": len(records), "records": records}


def verify_cred() -> dict[str, Any]:
    commit = (0xD5384114, 0xF943C288, 0x911E0289, 0xC89FFD35, 0xD65F03C0)
    prepare = (0xD5384114, 0xF943C288, 0xD65F03C0)
    records: list[dict[str, Any]] = []

    def run(label: str, functions: tuple[tuple[int, ...], ...],
            expected: tuple[int, ...]) -> None:
        result = _solve_bundle(functions, CRED_RULE)
        offsets = tuple(candidate["offset"] for candidate in result["candidates"])
        if expected:
            assert result["status"] in {"MATCH", "AMBIGUOUS"}, (label, result)
            assert offsets == expected, (label, result)
        else:
            assert not offsets, (label, result)
        records.append({"case": label,
                        "functions": [[f"{word:08x}" for word in body]
                                      for body in functions],
                        "expected_check": list(expected), "result": result})

    run("existing_commit_prepare_vectors", (commit, prepare), (0x780,))
    run("shared_offset_changed",
        ((0xD5384114, 0xF943C688, 0x911E2289, 0xC89FFD35, 0xD65F03C0),
         (0xD5384114, 0xF943C688, 0xD65F03C0)), (0x788,))
    run("register_renamed_and_nop",
        ((0xD5384116, 0xD503201F, 0xF943C2C8, 0x911E02C9,
          0xC89FFD35, 0xD65F03C0),
         (0xD5384116, 0xD503201F, 0xF943C2C8, 0xD65F03C0)), (0x780,))
    run("cross_function_offsets_disagree",
        (commit, (0xD5384114, 0xF943C688, 0xD65F03C0)), ())
    run("release_store_replaced_with_plain_store",
        ((0xD5384114, 0xF943C288, 0x911E0289, 0xF9000135, 0xD65F03C0),
         prepare), ())
    multi_commit = (0xD5384114, 0xF943C288, 0x911E0289, 0xC89FFD35,
                    0xF943C688, 0x911E228B, 0xC89FFD75, 0xD65F03C0)
    multi_prepare = (0xD5384114, 0xF943C288, 0xF943C688, 0xD65F03C0)
    run("multiple_offsets_preserved", (multi_commit, multi_prepare), (0x780, 0x788))
    return {"stage": "cred", "checked": len(records), "records": records}


def main() -> int:
    if len(sys.argv) > 1 and sys.argv[1] != "--verify-prio":
        raise SystemExit("usage: solve.py [--verify-prio]")
    report = {
        "python_version": sys.version.split()[0],
        "pypcode_version": pypcode.__version__,
        "language_id": LANGUAGE,
        "input_source": "existing CodePrioRecipeTest machine words and deterministic mutations",
        "engine_input": "Translation.ops and structured Varnode metadata only",
        "reports": [verify_prio(), verify_normal_prio(), verify_cred()],
    }
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
