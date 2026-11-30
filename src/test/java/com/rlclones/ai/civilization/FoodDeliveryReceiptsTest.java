package com.rlclones.ai.civilization;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class FoodDeliveryReceiptsTest {
    @Test void partialAndLateReceiptsCreditOnlyOnceAcrossGiftEntities() {
        var ledger = new FoodDeliveryReceipts();
        UUID recipient=UUID.randomUUID(), stranger=UUID.randomUUID();
        UUID a=UUID.randomUUID(), b=UUID.randomUUID();
        var delivery=new FoodDeliveryReceipts.Delivery(recipient,"child",100);
        ledger.register(a,delivery,2);
        ledger.register(b,delivery,3);
        assertNull(ledger.accept(stranger,a,2,110));
        assertNull(ledger.accept(recipient,a,0,110));
        var first=ledger.accept(recipient,a,1,743);
        assertTrue(first.first());
        assertEquals(1,first.accepted());
        assertSame(delivery,first.delivery());
        var second=ledger.accept(recipient,a,9,744);
        assertFalse(second.first());
        assertEquals(1,second.accepted());
        assertNull(ledger.accept(recipient,a,2,745));
        var third=ledger.accept(recipient,b,3,746);
        assertFalse(third.first());
        assertEquals(3,third.accepted());
    }
    @Test void separateDeliveriesHaveSeparateCreditAndExpiredGiftsAreIgnored() {
        var ledger=new FoodDeliveryReceipts();
        UUID recipient=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID(), c=UUID.randomUUID();
        var old=new FoodDeliveryReceipts.Delivery(recipient,"child",100);
        var next=new FoodDeliveryReceipts.Delivery(recipient,"child",800);
        ledger.register(a,old,2);
        ledger.register(b,next,2);
        ledger.register(c,next,1);
        assertTrue(ledger.accept(recipient,b,2,801).first());
        assertTrue(ledger.accept(recipient,a,2,802).first());
        ledger.expire(800+FoodDeliveryReceipts.TTL+1);
        assertNull(ledger.accept(recipient,c,1,800+FoodDeliveryReceipts.TTL+1));
    }
    @Test void invalidGiftRegistrationAndClockRollbackAreRejected() {
        var ledger=new FoodDeliveryReceipts();
        UUID recipient=UUID.randomUUID(), gift=UUID.randomUUID();
        var d=new FoodDeliveryReceipts.Delivery(recipient,"child",100);
        assertThrows(IllegalArgumentException.class,()->ledger.register(gift,d,0));
        ledger.register(gift,d,1);
        assertThrows(IllegalArgumentException.class,()->ledger.register(gift,d,1));
        assertNull(ledger.accept(recipient,gift,1,99));
    }
}
