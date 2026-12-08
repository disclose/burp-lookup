package io.disclose.burplookup;

import burp.api.montoya.MontoyaApi;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * The suite tab that displays the most recent lookup (attribution header +
 * ranked contacts table) and an append-only activity log.
 *
 * <p>All public methods are safe to call from any thread; every Swing mutation
 * is marshalled onto the Event Dispatch Thread.</p>
 */
public class ResultsTab {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final String[] COLUMNS = {
            "Route", "Entity", "Relation", "Verified", "Type", "Confidence", "Contact", "Label", "Source"
    };

    private final MontoyaApi api;

    private final JPanel root;
    private final JTextArea attributionLabel;
    private final DefaultTableModel tableModel;
    private final JTextArea logArea;

    public ResultsTab(MontoyaApi api) {
        this.api = api;

        // Plain text, not an HTML JLabel: current Burp builds render label HTML as literal
        // tags (seen in Burp 2026.11.3), so the summary is built as text lines instead.
        JLabel styleSource = new JLabel();
        attributionLabel = new JTextArea(" Right-click a request and choose \"Find disclosure contact\" to begin.");
        attributionLabel.setEditable(false);
        attributionLabel.setFocusable(false);
        attributionLabel.setLineWrap(true);
        attributionLabel.setWrapStyleWord(true);
        attributionLabel.setOpaque(false);
        attributionLabel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        Font base = styleSource.getFont();
        attributionLabel.setFont(base.deriveFont(Font.PLAIN, base.getSize() + 1f));
        attributionLabel.setForeground(styleSource.getForeground());

        tableModel = new DefaultTableModel(COLUMNS, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false; // read-only results table
            }
        };
        JTable table = new JTable(tableModel);
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);

        JPanel resultsPanel = new JPanel(new BorderLayout());
        resultsPanel.add(attributionLabel, BorderLayout.NORTH);
        resultsPanel.add(new JScrollPane(table), BorderLayout.CENTER);

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel logPanel = new JPanel(new BorderLayout());
        JLabel logHeader = new JLabel(" Activity log");
        logHeader.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        logPanel.add(logHeader, BorderLayout.NORTH);
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, resultsPanel, logPanel);
        split.setResizeWeight(0.7);
        split.setBorder(null);

        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(" Disclosure Contact Lookup — powered by lookup.disclose.io");
        title.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        header.add(title);

        root = new JPanel(new BorderLayout());
        root.add(header, BorderLayout.NORTH);
        root.add(split, BorderLayout.CENTER);
    }

    public Component getComponent() {
        return root;
    }

    /** Called when a lookup is dispatched, before the network call returns. */
    public void showPending(String host) {
        SwingUtilities.invokeLater(() -> {
            attributionLabel.setText(" Looking up " + host + " …");
            tableModel.setRowCount(0);
            appendLog("Looking up " + host + " …");
        });
    }

    /** Called with a successful result. */
    public void showResult(String host, LookupResult result) {
        SwingUtilities.invokeLater(() -> {
            attributionLabel.setText(buildAttributionText(host, result));
            tableModel.setRowCount(0);

            List<LookupResult.ContactGroup> groups = result.contactGroups();
            int contactCount = 0;
            if (!groups.isEmpty()) {
                for (LookupResult.ContactGroup group : groups) {
                    for (LookupResult.Contact c : group.contacts()) {
                        addContactRow(group.routeClass(), group.entity(), group.relation(), c);
                        contactCount++;
                    }
                }
            } else {
                List<LookupResult.Contact> contacts = result.contactsInServerOrder();
                for (LookupResult.Contact c : contacts) {
                    addContactRow(c.routeClass(), c.entity(), c.relation(), c);
                    contactCount++;
                }
            }

            appendLog(String.format("%s -> status=%s, %d contact(s)%s",
                    host, result.status(), contactCount,
                    result.hasErrors() ? " (results may be incomplete)" : ""));
        });
    }

    private void addContactRow(String routeClass, String entity, String relation, LookupResult.Contact c) {
                tableModel.addRow(new Object[]{
                        routeClass,
                        entity,
                        relation,
                        c.verified() ? "yes" : "no",
                        c.type(),
                        c.confidence(),
                        c.value(),
                        c.deliveryAgent().isBlank() ? c.label() : c.label() + " via " + c.deliveryAgent(),
                        c.source()
                });
    }

    /** Called on lookup failure (offline, timeout, non-2xx, parse error). */
    public void showError(String host, String message) {
        SwingUtilities.invokeLater(() -> {
            attributionLabel.setText(" Lookup failed for " + host + ": " + message);
            tableModel.setRowCount(0);
            appendLog("ERROR " + host + ": " + message);
        });
    }

    /** One to three plain-text lines: host and status, the route headline, the owner. */
    static String buildAttributionText(String host, LookupResult result) {
        StringBuilder sb = new StringBuilder(" ");
        sb.append(nz(host));
        sb.append(" · ").append(nz(result.assetType()));
        sb.append(" · status: ").append(nz(result.status()));
        if (result.hasErrors()) {
            sb.append(" · results may be incomplete");
        }

        LookupResult.RouteSummary routeSummary = result.routeSummary();
        if (routeSummary != null && !routeSummary.headline().isBlank()) {
            sb.append("\n Route: ").append(routeSummary.headline());
        }

        sb.append("\n ");
        LookupResult.Attribution attr = result.attribution();
        if (attr != null && attr.organization() != null) {
            sb.append("Owner: ").append(attr.organization());
            if (attr.parentCompany() != null) {
                sb.append(" (parent: ").append(attr.parentCompany()).append(")");
            }
            if (attr.jurisdiction() != null) {
                sb.append(" · ").append(attr.jurisdiction());
            }
            if (attr.confidence() != null) {
                sb.append(" · confidence: ").append(attr.confidence());
            }
        } else {
            sb.append("No organization attributed.");
            String explanation = result.detailExplanation();
            if (explanation != null) {
                sb.append(" ").append(explanation);
            }
        }
        return sb.toString();
    }

    private void appendLog(String line) {
        logArea.append("[" + LocalTime.now().format(TIME_FMT) + "] " + line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
        // Mirror to Burp's own output log for power users.
        if (api != null) {
            api.logging().logToOutput(line);
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
