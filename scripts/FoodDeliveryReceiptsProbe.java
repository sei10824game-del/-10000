package com.rlclones.ai.civilization;
import java.util.UUID;
public final class FoodDeliveryReceiptsProbe {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        var ledger = new FoodDeliveryReceipts();
        UUID child=UUID.randomUUID(), stranger=UUID.randomUUID(), a=UUID.randomUUID(), b=UUID.randomUUID();
        var delivery=new FoodDeliveryReceipts.Delivery(child,"child",100);
        ledger.register(a,delivery,2);
        ledger.register(b,delivery,3);
        check(ledger.accept(stranger,a,2,110)==null);
        check(ledger.accept(child,a,0,110)==null);
        // Receipt arrives long after the original 100-tick task timeout.
        var first=ledger.accept(child,a,1,743);
        check(first.first() && first.accepted()==1 && first.delivery()==delivery);
        var second=ledger.accept(child,a,9,744);
        check(!second.first() && second.accepted()==1);
        check(ledger.accept(child,a,2,745)==null);
        var third=ledger.accept(child,b,3,746);
        check(!third.first() && third.accepted()==3);
        var next=new FoodDeliveryReceipts.Delivery(child,"child",800);
        UUID c=UUID.randomUUID();
        ledger.register(c,next,2);
        check(ledger.accept(child,c,2,801).first());
        UUID d=UUID.randomUUID();
        ledger.register(d,next,1);
        ledger.expire(800+FoodDeliveryReceipts.TTL+1);
        check(ledger.accept(child,d,1,800+FoodDeliveryReceipts.TTL+1)==null);
        System.out.println("Food delivery ledger checks passed");
    }
}
