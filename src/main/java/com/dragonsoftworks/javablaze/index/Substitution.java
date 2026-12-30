package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;

/** What each type variable in scope of a declaration stands for at one use of it. */
interface Substitution {

    /** Nothing is known of any variable. */
    Substitution NONE = variable -> null;

    /** The type the variable stands for; null when nothing tells. */
    T of(String variable);
}
