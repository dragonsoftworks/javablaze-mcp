package com.dragonsoftworks.javablaze.model;

/** One written name that may be a member: {@code owner} is the receiver, null for a bare name. */
public record MemberUse(Ctx ctx, int line, String name, TExpr owner) {}
