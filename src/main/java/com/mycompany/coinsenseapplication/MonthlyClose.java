package com.mycompany.coinsenseapplication;

import java.time.YearMonth;

final class MonthlyClose {
    private MonthlyClose() {}

    static void close(Ledger db, YearMonth month, int[] allocation) {
        if (allocation == null || allocation.length != 3) throw new IllegalArgumentException("Supply three budget allocations.");
        Finance.allocate(0, allocation[0], allocation[1], allocation[2]);
        YearMonth next = month.plusMonths(1);
        Validation.date(next.atDay(1));
        db.run(c -> {
            int changed = Ledger.update(c, "INSERT OR IGNORE INTO month_close VALUES (?,?,?,?)",
                    month.toString(), allocation[0], allocation[1], allocation[2]);
            if (changed != 0) {
                Ledger.update(c, """
                    INSERT INTO setting VALUES ('activeMonth',?) ON CONFLICT(key)
                    DO UPDATE SET value=MAX(setting.value,excluded.value)
                    """, next.toString());
                db.generate(c, next);
            }
            return null;
        });
    }
}
