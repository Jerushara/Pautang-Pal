package utangpal;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/** Read-only ISO date field with a clickable month calendar. */
public final class DatePickerField extends JPanel {
    private final JTextField display = new JTextField(10);
    private LocalDate date;

    public DatePickerField(LocalDate initialDate) {
        super(new BorderLayout(4, 0));
        setOpaque(false);

        display.setEditable(false);
        display.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        display.setToolTipText("Click to choose a date");
        display.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                showCalendar();
            }
        });

        JButton calendar = new JButton("\u25A6");
        calendar.setMargin(new Insets(2, 8, 2, 8));
        calendar.setFocusable(false);
        calendar.setToolTipText("Choose date");
        calendar.getAccessibleContext().setAccessibleName("Open date picker");
        calendar.addActionListener(e -> showCalendar());

        add(display, BorderLayout.CENTER);
        add(calendar, BorderLayout.EAST);
        setDate(initialDate);
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = Objects.requireNonNull(date, "date");
        display.setText(date.toString());
    }

    private void showCalendar() {
        Window owner = SwingUtilities.getWindowAncestor(this);
        CalendarDialog dialog = new CalendarDialog(owner);
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private final class CalendarDialog extends JDialog {
        private final JLabel monthLabel = new JLabel("", SwingConstants.CENTER);
        private final JPanel days = new JPanel(new GridLayout(0, 7, 4, 4));
        private YearMonth shownMonth = YearMonth.from(date);

        CalendarDialog(Window owner) {
            super(owner, "Choose date", Dialog.ModalityType.APPLICATION_MODAL);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
            setResizable(false);

            JButton previous = new JButton("<");
            JButton next = new JButton(">");
            previous.addActionListener(e -> {
                shownMonth = shownMonth.minusMonths(1);
                renderMonth();
            });
            next.addActionListener(e -> {
                shownMonth = shownMonth.plusMonths(1);
                renderMonth();
            });

            JPanel navigation = new JPanel(new BorderLayout(8, 0));
            navigation.add(previous, BorderLayout.WEST);
            monthLabel.setFont(Theme.sans(java.awt.Font.BOLD, 15f));
            navigation.add(monthLabel, BorderLayout.CENTER);
            navigation.add(next, BorderLayout.EAST);

            JPanel content = new JPanel(new BorderLayout(0, 10));
            content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            content.add(navigation, BorderLayout.NORTH);
            content.add(days, BorderLayout.CENTER);

            JButton today = new JButton("Today");
            today.addActionListener(e -> {
                setDate(LocalDate.now());
                dispose();
            });
            JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            footer.add(today);
            content.add(footer, BorderLayout.SOUTH);

            setContentPane(content);
            renderMonth();
            pack();
        }

        private void renderMonth() {
            monthLabel.setText(shownMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())));
            days.removeAll();
            for (DayOfWeek day : DayOfWeek.values()) {
                JLabel heading = new JLabel(day.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()),
                        SwingConstants.CENTER);
                days.add(heading);
            }

            LocalDate first = shownMonth.atDay(1);
            int leadingBlanks = first.getDayOfWeek().getValue() - 1;
            for (int i = 0; i < leadingBlanks; i++) days.add(new JLabel(""));

            for (int day = 1; day <= shownMonth.lengthOfMonth(); day++) {
                LocalDate candidate = shownMonth.atDay(day);
                JButton button = new JButton(Integer.toString(day));
                button.setPreferredSize(new Dimension(38, 32));
                button.setMargin(new Insets(2, 2, 2, 2));
                button.setFocusable(false);
                if (candidate.equals(date)) {
                    button.setBackground(Theme.INDIGO);
                    button.setForeground(Color.WHITE);
                    button.setOpaque(true);
                } else if (candidate.equals(LocalDate.now())) {
                    button.setBorder(BorderFactory.createLineBorder(Theme.INDIGO));
                }
                button.addActionListener(e -> {
                    setDate(candidate);
                    dispose();
                });
                days.add(button);
            }

            int trailingBlanks = (7 - (leadingBlanks + shownMonth.lengthOfMonth()) % 7) % 7;
            for (int i = 0; i < trailingBlanks; i++) days.add(new JLabel(""));
            days.revalidate();
            days.repaint();
            pack();
        }
    }
}
