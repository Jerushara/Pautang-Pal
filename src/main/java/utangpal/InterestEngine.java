package utangpal;

import java.util.List;

/** Applies monthly interest to unpaid balances. Called by the Timer events in MainFrame. */
public class InterestEngine {
    /** Returns how many loans were charged. Catches up missed months if the app was closed. */
    public static int run() {
        int loans = 0;
        for (Object[] r : Dao.dueInterest()) {
            int id = ((Number) r[0]).intValue();
            double total = 0, rate = 0;
            int months = 0;
            for (int guard = 0; guard < 60; guard++) {
                List<Object[]> li = Dao.rows("SELECT balance,monthly_rate,next_interest_date FROM v_loans " +
                        "WHERE id=? AND balance>0 AND next_interest_date<=CURDATE()", id);
                if (li.isEmpty()) break;
                double bal = ((Number) li.get(0)[0]).doubleValue();
                rate = ((Number) li.get(0)[1]).doubleValue();
                java.sql.Date next = java.sql.Date.valueOf(String.valueOf(li.get(0)[2]));
                double amt = Math.round(bal * rate) / 100.0;  // bal * rate% , rounded to centavos
                if (!Dao.chargeInterest(id, next, amt, rate, bal)) break;   // laing PC na ang nakahimo
                total += amt;
                months++;
            }
            if (months > 0) {
                loans++;
                Reminder.interestApplied(id, total, months, rate);
            }
        }
        return loans;
    }
}
