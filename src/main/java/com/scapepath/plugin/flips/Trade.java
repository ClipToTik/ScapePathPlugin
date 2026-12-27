/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import com.scapepath.plugin.transport.JsonWriter;
import lombok.Value;

/** One finished trade from the Grand Exchange history tab. */
@Value
class Trade
{
	boolean sale;
	int itemId;
	int quantity;
	/** The gp for the whole trade, before tax. */
	long gp;

	void write(JsonWriter w)
	{
		w.beginObject()
			.name("side").value(sale ? "SELL" : "BUY")
			.name("itemId").value(itemId)
			.name("quantity").value(quantity)
			.name("gp").value(gp)
			.endObject();
	}
}
