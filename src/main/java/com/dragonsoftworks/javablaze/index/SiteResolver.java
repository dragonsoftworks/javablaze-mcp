package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Res;
import com.dragonsoftworks.javablaze.model.Site;

/** Resolves a call site: typing an expression needs it back from the call targets. */
interface SiteResolver {
    Res resolve(Site s);
}
