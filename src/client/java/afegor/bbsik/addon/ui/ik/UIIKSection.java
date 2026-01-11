package afegor.bbsik.addon.ui.ik;

import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.BBSSettings;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIListOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlayPanel;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.UIDataUtils;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import mchorse.bbs_mod.utils.colors.Colors;
import afegor.bbsik.addon.ik.AxisConstraint;
import afegor.bbsik.addon.ik.IKBoneEntry;
import afegor.bbsik.addon.ik.IKChain;
import afegor.bbsik.addon.ik.IKConfig;
import afegor.bbsik.addon.ik.IKConfigIO;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class UIIKSection extends UIElement
{
    private final UIToggle enable;
    private final UIElement chainsContainer;
    private final UIButton save;

    private static final int ROW_H = 20;
    private static final int LOCATOR_INSET = 30; /* 40 from panel border minus section padding(10) */
    private static final int BONE_INSET = 50;    /* 60 from panel border minus section padding(10) */
    private static final int V_SPACING = 10;
    private static final int CONSTRAINT_SPACING = 4;
    private static final int NOT_SET_BG = Colors.setA(Colors.ORANGE, 0.62F);
    private static final int NOT_SET_BORDER = Colors.setA(Colors.ORANGE, 0.92F);
    private static final int SELECTED_BG = Colors.A50 | BBSSettings.primaryColor.get();
    private static final int HIGHLIGHT_H = 14;

    private String modelId = "";
    private final IKConfig config = new IKConfig();
    private List<String> availableBones = Collections.emptyList();

    public UIIKSection()
    {
        this.enable = new UIToggle(IKey.raw("Enable IK"), (b) ->
        {
            this.config.enabled = b.getValue();
            /* Rebuild so empty state (RMB hint) appears immediately on enable. */
            this.rebuildChainsUI();
        });

        this.chainsContainer = new UIElement();
        this.chainsContainer.column(V_SPACING).vertical().stretch();
        /* Make empty container still clickable for RMB context menu. */
        this.chainsContainer.minH(20);

        /* Right-click context menu (BBS style) for add/remove actions */
        this.chainsContainer.context((menu) ->
        {
            if (this.config.enabled)
            {
                menu.action(Icons.ADD, IKey.raw("Add chain"), () ->
                {
                    IKChain chain = new IKChain();
                    this.config.chains.add(chain);
                    this.rebuildChainsUI();
                });
            }
        });

        /* Also attach to the whole section so it's reachable anywhere (e.g. when list is empty). */
        this.context((menu) ->
        {
            if (this.config.enabled)
            {
                menu.action(Icons.ADD, IKey.raw("Add chain"), () ->
                {
                    IKChain chain = new IKChain();
                    this.config.chains.add(chain);
                    this.rebuildChainsUI();
                });
            }
        });

        this.save = new UIButton(IKey.raw("Save IK Changes"), (b) ->
        {
            IKConfigIO.writeMerged(this.modelId, this.config);
        });

        this.column(V_SPACING).vertical().stretch().padding(10);
        /* chainsContainer is conditionally inserted between enable and save */
        this.add(this.enable, this.save);

        this.updateVisibility();
        this.requestLayout();
    }

    public void setContext(String modelId, List<String> bones, IKConfig loaded)
    {
        this.modelId = modelId == null ? "" : modelId;
        this.availableBones = bones == null ? Collections.emptyList() : new ArrayList<>(bones);
        Collections.sort(this.availableBones, String::compareToIgnoreCase);

        this.config.enabled = loaded != null && loaded.enabled;
        this.config.debug = loaded != null && loaded.debug;
        this.config.chains.clear();
        if (loaded != null)
        {
            this.config.chains.addAll(loaded.chains);
        }

        this.enable.setValue(this.config.enabled);

        this.rebuildChainsUI();
        this.updateVisibility();
    }

    private void updateVisibility()
    {
        boolean canEdit = !this.availableBones.isEmpty();

        /* ColumnResizer doesn't skip invisible elements; remove/add container to avoid gaps. */
        if (this.config.enabled)
        {
            if (this.chainsContainer.getParent() != this)
            {
                this.addAfter(this.enable, this.chainsContainer);
            }
        }
        else
        {
            if (this.chainsContainer.getParent() == this)
            {
                this.remove(this.chainsContainer);
            }
        }

        /* Allow saving disabled IK state too. */
        this.save.setVisible(true);

        this.chainsContainer.setEnabled(this.config.enabled && canEdit);
        this.save.setEnabled(!this.modelId.isEmpty());
    }

    @Override
    public void render(UIContext context)
    {
        this.renderPanelBackground(context);
        super.render(context);
    }

    private void renderPanelBackground(UIContext context)
    {
        int primary = BBSSettings.primaryColor.get();
        int glowOpaque = Colors.A25 | primary;
        int glowShadow = primary;

        /* Glow like BBS overlay panels (Entity selector vibe) */
        context.batcher.dropShadow(this.area.x, this.area.y, this.area.ex(), this.area.ey(), 10, glowOpaque, glowShadow);

        /* Main background (keep black) */
        this.area.render(context.batcher, Colors.A100);
    }

    private void rebuildChainsUI()
    {
        this.chainsContainer.removeAll();

        if (this.config.enabled && this.config.chains.isEmpty())
        {
            /* Hint needs fixed height so it doesn't get squeezed by column spacing */
            this.chainsContainer.add(new UIRightClickHint().h(90));
        }

        for (int i = 0; i < this.config.chains.size(); i++)
        {
            IKChain chain = this.config.chains.get(i);
            UIIKChainEditor editor = new UIIKChainEditor(i, chain);

            this.chainsContainer.add(editor);
        }

        this.chainsContainer.resize();
        this.updateVisibility();
        this.requestLayout();
    }

    private void requestLayout()
    {
        this.resize();

        UIElement parent = this.getParent();

        for (int i = 0; i < 5 && parent != null; i++)
        {
            parent.resize();

            if (parent instanceof UIScrollView)
            {
                break;
            }

            parent = parent.getParent();
        }
    }

    private void pickBone(String title, String current, java.util.function.Consumer<String> set)
    {
        UIListOverlayPanel panel = new UIListOverlayPanel(IKey.raw(title), (value) ->
        {
            set.accept(value);
            this.rebuildChainsUI();
        });

        panel.addValues(this.availableBones);
        panel.list.list.sort();
        panel.setValue(current);

        UIOverlay.addOverlay(this.getContext(), panel);
    }

    private void pickSolver(String title, IKChain chain, UIElement anchor)
    {
        if (chain == null)
        {
            return;
        }

        UIListOverlayPanel panel = new UIListOverlayPanel(IKey.raw(title), (value) ->
        {
            chain.solver = IKChain.Solver.fromUi(value);
            this.rebuildChainsUI();
        });

        java.util.List<String> values = new java.util.ArrayList<>();
        for (IKChain.Solver s : IKChain.Solver.values())
        {
            values.add(s.ui);
        }
        panel.addValues(values);

        IKChain.Solver cur = chain.solver == null ? IKChain.Solver.AUTO : chain.solver;
        panel.setValue(cur.ui);

        if (anchor != null)
        {
            this.addBoundedOverlay(panel, anchor);
        }
        else
        {
            UIOverlay.addOverlay(this.getContext(), panel);
        }
    }

    /**
     * Open an overlay panel that is clamped to this IK section bounds.
     * This prevents list panels from covering UI outside the IK panel.
     */
    private void addBoundedOverlay(UIOverlayPanel panel, UIElement anchor)
    {
        UIContext context = this.getContext();

        if (context == null || context.menu == null || context.menu.overlay == null)
        {
            UIOverlay.addOverlay(this.getContext(), panel);
            return;
        }

        /* Full-screen overlay to allow click-outside-to-close, but the panel itself is bounded to IK area. */
        UIOverlay overlay = new UIOverlay().noBackground();
        overlay.full(context.menu.overlay);

        UIElement bounds = new UIElement();
        bounds.relative(overlay).x(this.area.x).y(this.area.y).w(this.area.w).h(this.area.h);

        overlay.add(bounds);

        int boundsW = Math.max(bounds.area.w, 0);
        int boundsH = Math.max(bounds.area.h, 0);

        int panelW = 240;
        int panelH = 240;

        /* Clamp panel size to bounds (keep a little padding). */
        panelW = Math.min(panelW, Math.max(140, boundsW - 10));
        panelH = Math.min(panelH, Math.max(120, boundsH - 10));

        int bx = this.area.x;
        int by = this.area.y;

        int x = anchor.area.ex() - bx - panelW;
        int y = anchor.area.ey() - by + 2;

        /* If not enough space below, open upwards. */
        if (y + panelH > boundsH)
        {
            y = anchor.area.y - by - panelH - 2;
        }

        /* Clamp to bounds. */
        x = Math.max(0, Math.min(x, Math.max(0, boundsW - panelW)));
        y = Math.max(0, Math.min(y, Math.max(0, boundsH - panelH)));

        panel.relative(bounds).x(x).y(y).w(panelW).h(panelH).anchor(0F, 0F).bounds(bounds, 0);

        context.menu.overlay.add(overlay);
        overlay.add(panel);
        context.menu.overlay.resize();
    }

    private static String solverHelpShort(IKChain.Solver solver)
    {
        IKChain.Solver s = solver == null ? IKChain.Solver.AUTO : solver;
        return switch (s)
        {
            case AUTO -> "Auto: CCD if constraints/pole enabled, else FABRIK";
            case CCD -> "CCD: constraints+poles during iterations";
            case FABRIK -> "FABRIK: constraints+poles applied after iterations";
            case CONSTRAINED_FABRIK -> "Constrained FABRIK: constraints+poles during iterations";
        };
    }

    private static String solverHelpLong(IKChain.Solver solver)
    {
        IKChain.Solver s = solver == null ? IKChain.Solver.AUTO : solver;
        return switch (s)
        {
            case AUTO ->
                "Auto:\n" +
                    "- If any constraints/pole are enabled: CCD\n" +
                    "- Otherwise: FABRIK";
            case CCD ->
                "CCD:\n" +
                    "- Applies constraints during iterations (Euler clamps)\n" +
                    "- Applies pole/continuity during iterations";
            case FABRIK ->
                "FABRIK:\n" +
                    "- Runs classic FABRIK iterations first\n" +
                    "- Applies constraints + pole/continuity once AFTER iterations (post-process)";
            case CONSTRAINED_FABRIK ->
                "Constrained FABRIK:\n" +
                    "- FABRIK sweeps with constraints + pole/continuity applied DURING iterations";
        };
    }

    private class UIIKChainEditor extends UIElement
    {
        private final IKChain chain;
        private final UIToggle enabled;
        private final UIElement bonesContainer;

        public UIIKChainEditor(int index, IKChain chain)
        {
            this.chain = chain;

            this.enabled = new UIToggle(IKey.raw("Enabled"), (b) -> this.chain.enabled = b.getValue());
            this.enabled.setValue(chain.enabled);

            this.bonesContainer = new UIElement();
            this.bonesContainer.column(V_SPACING).vertical().stretch();

            String locator = chain.locator == null ? "" : chain.locator;
            UIElement locatorRow = new UIPaddedLabelRow(
                LOCATOR_INSET,
                LOCATOR_INSET,
                IKey.raw(locator.isEmpty() ? "Locator: (not set)" : ("Locator: " + locator)),
                () -> chain.locator == null || chain.locator.isEmpty(),
                () -> chain.locator != null && !chain.locator.isEmpty()
            );

            /* Header row with proper vertical alignment */
            UIElement chainLabel = UI.label(IKey.raw("Chain " + (index + 1)), ROW_H);
            if (chainLabel instanceof mchorse.bbs_mod.ui.framework.elements.utils.UILabel label)
            {
                label.labelAnchor(0F, 0.5F);
            }

            this.enabled.h(ROW_H).w(80);

            IKChain.Solver solver = chain.solver == null ? IKChain.Solver.AUTO : chain.solver;
            UIButton solverDropdown = new UIButton(IKey.raw(solver.ui), (b) -> pickSolver("Select solver", chain, b));
            solverDropdown.h(ROW_H).w(150).tooltip(IKey.raw(solverHelpLong(solver)));

            UIElement solverHelpLabel = UI.label(IKey.raw(solverHelpShort(solver)), ROW_H);
            if (solverHelpLabel instanceof mchorse.bbs_mod.ui.framework.elements.utils.UILabel help)
            {
                help.labelAnchor(0F, 0.5F);
            }

            UIElement helpRow = new UIElement();
            helpRow.w(1F).h(ROW_H);
            helpRow.row(0).height(ROW_H);
            helpRow.add(spacer(LOCATOR_INSET), solverHelpLabel, spacer(LOCATOR_INSET));

            this.column(V_SPACING).vertical().stretch();
            this.add(
                UI.row(0, 0, ROW_H, chainLabel, this.enabled, solverDropdown).h(ROW_H),
                helpRow,
                locatorRow,
                this.bonesContainer
            );

            for (int i = 0; i < chain.bones.size(); i++)
            {
                IKBoneEntry bone = chain.bones.get(i);
                this.bonesContainer.add(new UIIKBoneEditor(this.chain, i, bone));
            }

            this.bonesContainer.resize();

            /* Chain-level context menu (right click) */
            this.context((menu) ->
            {
                /* Order: Select locator -> Add bone -> Add chain -> Remove chain */
                menu.action(Icons.SEARCH, IKey.raw(chain.locator == null || chain.locator.isEmpty() ? "Select locator" : ("Locator: " + chain.locator)), () ->
                {
                    pickBone("Select locator", chain.locator, (value) -> chain.locator = value);
                });

                boolean hasLocator = chain.locator != null && !chain.locator.isEmpty();
                boolean canAddBone = hasLocator && chain.bones.isEmpty();

                if (!canAddBone && !chain.bones.isEmpty())
                {
                    IKBoneEntry last = chain.bones.get(chain.bones.size() - 1);
                    canAddBone = hasLocator && last != null && last.name != null && !last.name.isEmpty();
                }

                if (canAddBone)
                {
                    menu.action(Icons.ADD, IKey.raw("Add bone"), () ->
                    {
                        IKBoneEntry entry = new IKBoneEntry();
                        /* Always create constraints block, but disabled by default */
                        entry.hasConstraints = true;
                        entry.constraintsEnabled = false;

                        /* Always create pole block, but disabled by default */
                        entry.hasPole = true;
                        entry.poleEnabled = false;
                        chain.bones.add(entry);
                        rebuildChainsUI();
                    });
                }

                menu.action(Icons.ADD, IKey.raw("Add chain"), () ->
                {
                    IKChain newChain = new IKChain();
                    config.chains.add(newChain);
                    rebuildChainsUI();
                });

                menu.action(Icons.REMOVE, IKey.raw("Remove chain"), () ->
                {
                    config.chains.remove(chain);
                    rebuildChainsUI();
                });
            });
        }
    }

    private class UIIKBoneEditor extends UIElement
    {
        private final IKChain chain;
        private final IKBoneEntry bone;

        public UIIKBoneEditor(IKChain chain, int index, IKBoneEntry bone)
        {
            this.chain = chain;
            this.bone = bone;

            this.column(V_SPACING).vertical().stretch();

            String name = bone.name == null ? "" : bone.name;
            String title = "Bone " + (index + 1) + (name.isEmpty() ? ": (not set)" : (": " + name));
            UIElement titleRow = new UIPaddedLabelRow(
                BONE_INSET,
                BONE_INSET,
                IKey.raw(title),
                () -> this.bone.name == null || this.bone.name.isEmpty(),
                () -> this.bone.name != null && !this.bone.name.isEmpty()
            );

            this.add(titleRow);

            /* Constraints are hidden by default; if absent/disabled, it means "no limits" */
            if (this.bone.hasConstraints && this.bone.constraintsEnabled)
            {
                UIElement constraints = new UIElement();
                constraints.w(1F);
                constraints.column(CONSTRAINT_SPACING).vertical().stretch();
                constraints.add(
                    sectionLabelRow("Constraints"),
                    constraintsRow("X", bone.x),
                    constraintsRow("Y", bone.y),
                    constraintsRow("Z", bone.z)
                );

                this.add(constraints);
            }

            if (this.bone.hasPole && this.bone.poleEnabled)
            {
                UIElement pole = new UIElement();
                pole.w(1F);
                pole.column(CONSTRAINT_SPACING).vertical().stretch();
                pole.add(sectionLabelRow("Pole vector"));
                pole.add(poleRow(bone));
                this.add(pole);
            }

            /* Bone-level context menu (right click) */
            this.context((menu) ->
            {
                /* Order: Select bone -> Add bone -> Add constraint -> Add chain -> Remove bone -> Remove constraint -> Remove chain */
                boolean boneSelected = this.bone.name != null && !this.bone.name.isEmpty();
                boolean hasLocator = this.chain.locator != null && !this.chain.locator.isEmpty();
                boolean canAddBoneHere = hasLocator && this.bone.name != null && !this.bone.name.isEmpty();
                menu.action(Icons.SEARCH, IKey.raw(bone.name == null || bone.name.isEmpty() ? "Select bone" : ("Select bone (" + bone.name + ")")), () ->
                {
                    pickBone("Select bone", bone.name, (value) -> this.bone.name = value);
                });

                if (canAddBoneHere && !this.chain.bones.isEmpty() && this.chain.bones.get(this.chain.bones.size() - 1) == this.bone)
                {
                    menu.action(Icons.ADD, IKey.raw("Add bone"), () ->
                    {
                        IKBoneEntry entry = new IKBoneEntry();
                        /* Always create constraints block, but disabled by default */
                        entry.hasConstraints = true;
                        entry.constraintsEnabled = false;

                        /* Always create pole block, but disabled by default */
                        entry.hasPole = true;
                        entry.poleEnabled = false;
                        this.chain.bones.add(entry);
                        rebuildChainsUI();
                    });
                }

                if (boneSelected && (!this.bone.hasConstraints || !this.bone.constraintsEnabled))
                {
                    menu.action(Icons.ADD, IKey.raw("Add constraints"), () ->
                    {
                        this.bone.hasConstraints = true;
                        this.bone.constraintsEnabled = true;
                        rebuildChainsUI();
                    });
                }
                else if (this.bone.hasConstraints && this.bone.constraintsEnabled)
                {
                    menu.action(Icons.REMOVE, IKey.raw("Remove constraints"), () ->
                    {
                        /* Keep constraints in config, but disable them */
                        this.bone.constraintsEnabled = false;
                        rebuildChainsUI();
                    });
                }

                if (boneSelected && (!this.bone.hasPole || !this.bone.poleEnabled))
                {
                    menu.action(Icons.ADD, IKey.raw("Add pole"), () ->
                    {
                        this.bone.hasPole = true;
                        this.bone.poleEnabled = true;
                        rebuildChainsUI();
                    });
                }
                else if (this.bone.hasPole && this.bone.poleEnabled)
                {
                    menu.action(Icons.REMOVE, IKey.raw("Remove pole"), () ->
                    {
                        /* Keep pole in config, but disable it */
                        this.bone.poleEnabled = false;
                        rebuildChainsUI();
                    });
                }

                menu.action(Icons.ADD, IKey.raw("Add chain"), () ->
                {
                    IKChain newChain = new IKChain();
                    config.chains.add(newChain);
                    rebuildChainsUI();
                });

                menu.action(Icons.REMOVE, IKey.raw("Remove bone"), () ->
                {
                    for (IKChain chainIter : config.chains)
                    {
                        if (chainIter.bones.remove(this.bone))
                        {
                            break;
                        }
                    }

                    rebuildChainsUI();
                });

                menu.action(Icons.REMOVE, IKey.raw("Remove chain"), () ->
                {
                    config.chains.remove(this.chain);
                    rebuildChainsUI();
                });
            });
        }

        private UIElement constraintsRow(String axis, AxisConstraint constraint)
        {
            UITrackpad min = new UITrackpad((v) -> constraint.min = v.doubleValue());
            UITrackpad max = new UITrackpad((v) -> constraint.max = v.doubleValue());

            min.onlyNumbers().tooltip(IKey.raw(axis + " min"));
            max.onlyNumbers().tooltip(IKey.raw(axis + " max"));

            int axisColor = Colors.WHITE;
            if ("X".equals(axis)) axisColor = Colors.RED;
            else if ("Y".equals(axis)) axisColor = Colors.GREEN;
            else if ("Z".equals(axis)) axisColor = Colors.BLUE;

            /* Color the numeric inputs and allow wide values (defaults are ±360 only). */
            min.textbox.setColor(axisColor);
            max.textbox.setColor(axisColor);

            min.setValue(constraint.min);
            max.setValue(constraint.max);

            UIElement row = UI.row(5, 0, ROW_H, min, max).h(ROW_H);
            row.w(1F);

            UIElement padded = new UIElement();
            padded.w(1F).h(ROW_H);
            padded.row(0).height(ROW_H);
            padded.add(spacer(BONE_INSET), row, spacer(BONE_INSET));

            return padded;
        }

        private UIElement sectionLabelRow(String label)
        {
            UIElement labelElement = UI.label(IKey.raw(label == null ? "" : label), ROW_H).w(1F);
            if (labelElement instanceof mchorse.bbs_mod.ui.framework.elements.utils.UILabel uiLabel)
            {
                uiLabel.labelAnchor(0F, 0.5F);
            }

            UIElement padded = new UIElement();
            padded.w(1F).h(ROW_H);
            padded.row(0).height(ROW_H);
            padded.add(spacer(BONE_INSET), labelElement, spacer(BONE_INSET));

            return padded;
        }

        private UIElement poleRow(IKBoneEntry bone)
        {
            UITrackpad px = new UITrackpad((v) -> bone.poleX = v.doubleValue());
            UITrackpad py = new UITrackpad((v) -> bone.poleY = v.doubleValue());
            UITrackpad pz = new UITrackpad((v) -> bone.poleZ = v.doubleValue());

            px.onlyNumbers().tooltip(IKey.raw("Pole X (pixels, local to this bone pivot)"));
            py.onlyNumbers().tooltip(IKey.raw("Pole Y (pixels, local to this bone pivot)"));
            pz.onlyNumbers().tooltip(IKey.raw("Pole Z (pixels, local to this bone pivot)"));

            px.textbox.setColor(Colors.RED);
            py.textbox.setColor(Colors.GREEN);
            pz.textbox.setColor(Colors.BLUE);

            px.setValue(bone.poleX);
            py.setValue(bone.poleY);
            pz.setValue(bone.poleZ);

            UIElement row = UI.row(5, 0, ROW_H, px, py, pz).h(ROW_H);
            row.w(1F);

            UIElement padded = new UIElement();
            padded.w(1F).h(ROW_H);
            padded.row(0).height(ROW_H);
            padded.add(spacer(BONE_INSET), row, spacer(BONE_INSET));

            return padded;
        }
    }

    private static UIElement spacer(int width)
    {
        return new UIElement().w(width).h(1);
    }

    private static class UIPaddedLabelRow extends UIElement
    {
        private final int left;
        private final int right;
        private final java.util.function.BooleanSupplier highlight;
        private final java.util.function.BooleanSupplier selected;

        public UIPaddedLabelRow(int left, int right, IKey label, java.util.function.BooleanSupplier highlight, java.util.function.BooleanSupplier selected)
        {
            super();

            this.left = Math.max(0, left);
            this.right = Math.max(0, right);
            this.highlight = highlight == null ? () -> false : highlight;
            this.selected = selected == null ? () -> false : selected;

            this.w(1F).h(ROW_H);
            this.row(0).height(ROW_H);

            UIElement labelElement = UI.label(label, ROW_H).w(1F);
            if (labelElement instanceof mchorse.bbs_mod.ui.framework.elements.utils.UILabel uiLabel)
            {
                uiLabel.labelAnchor(0F, 0.5F);
            }

            this.add(spacer(this.left), labelElement, spacer(this.right));
        }

        @Override
        public void render(UIContext context)
        {
            /* Blue selection highlight like BBS lists */
            if (this.selected.getAsBoolean())
            {
                int y1 = this.area.y + (this.area.h - HIGHLIGHT_H) / 2;
                int y2 = y1 + HIGHLIGHT_H;
                context.batcher.box(this.area.x, y1, this.area.ex(), y2, SELECTED_BG);
            }
            else if (this.highlight.getAsBoolean())
            {
                int y1 = this.area.y + (this.area.h - HIGHLIGHT_H) / 2;
                int y2 = y1 + HIGHLIGHT_H;
                context.batcher.box(this.area.x, y1, this.area.ex(), y2, NOT_SET_BG);
                context.batcher.outline(this.area.x, y1, this.area.ex(), y2, NOT_SET_BORDER);
            }

            super.render(context);
        }
    }

    /**
     * Reuses BBS's built-in animated "Right click" hint rendering.
     */
    private static class UIRightClickHint extends UIElement
    {
        public UIRightClickHint()
        {
            super();

            this.culled = false;
        }

        @Override
        public void render(mchorse.bbs_mod.ui.framework.UIContext context)
        {
            context.batcher.clip(this.area, context);
            UIDataUtils.renderRightClickHere(context, this.area);
            context.batcher.unclip(context);
            super.render(context);
        }
    }
}
