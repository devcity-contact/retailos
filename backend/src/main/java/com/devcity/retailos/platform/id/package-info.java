/**
 * Ids (CORE-01): every primary key is a UUIDv7 (../Doc/data-model.html#conventions), made by {@link
 * com.devcity.retailos.platform.id.Ids#newId()} on the server, by {@code uuidv7()} in the database,
 * or by the register for the facts it creates, where the id is also the idempotency key (INV-05).
 */
package com.devcity.retailos.platform.id;
