package com.github.irybov.account;

import java.util.List;

public record CursorPage<T>(List<T> content, String nextCursor, boolean hasNext) {}
