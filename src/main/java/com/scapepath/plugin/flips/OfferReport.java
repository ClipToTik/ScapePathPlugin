/*
 * Copyright (c) 2026, ScapePath
 * All rights reserved. BSD 2-Clause. See LICENSE file.
 */
package com.scapepath.plugin.flips;

import com.scapepath.plugin.transport.JsonWriter;
import lombok.Value;
import net.runelite.api.GrandExchangeOfferState;

/** How one Grand Exchange slot stood at one moment. Quantity and spent are the totals so far. */
@Value
class OfferReport
{
	int slot;
	GrandExchangeOfferState state;
	int itemId;
	long price;
	int totalQuantity;
	int quantity;
	long spent;

	boolean isEmpty()
	{
		return state == GrandExchangeOfferState.EMPTY;
	}

	/** Still filling, so another report about it is likely. */
	boolean isFilling()
	{
		return state == GrandExchangeOfferState.BUYING || state == GrandExchangeOfferState.SELLING;
	}

	private boolean isBuy()
	{
		return state == GrandExchangeOfferState.BUYING || state == GrandExchangeOfferState.BOUGHT
			|| state == GrandExchangeOfferState.CANCELLED_BUY;
	}

	/** The website refuses a whole request over one report like this, so it must never be queued. */
	boolean isValid()
	{
		return slot >= 0 && slot <= 7 && (isEmpty()
			|| itemId > 0 && price > 0 && totalQuantity > 0 && quantity >= 0 && quantity <= totalQuantity
			&& spent >= 0 && (quantity == 0) == (spent == 0));
	}

	/**
	 * True when this is the same offer as {@code earlier}, further along, so the earlier report
	 * says nothing this one doesn't. A report of 0 is never replaced: it is what tells a new
	 * offer apart from the same one placed before.
	 */
	boolean replaces(OfferReport earlier)
	{
		return !isEmpty() && earlier.isFilling() && earlier.quantity > 0
			&& slot == earlier.slot && isBuy() == earlier.isBuy() && itemId == earlier.itemId
			&& price == earlier.price && totalQuantity == earlier.totalQuantity
			&& quantity >= earlier.quantity && spent >= earlier.spent;
	}

	void write(JsonWriter w, long seq)
	{
		w.beginObject()
			.name("seq").value(seq)
			.name("slot").value(slot)
			.name("state").value(state.name());
		if (!isEmpty())
		{
			w.name("itemId").value(itemId)
				.name("price").value(price)
				.name("totalQuantity").value(totalQuantity)
				.name("quantity").value(quantity)
				.name("spent").value(spent);
		}
		w.endObject();
	}
}
