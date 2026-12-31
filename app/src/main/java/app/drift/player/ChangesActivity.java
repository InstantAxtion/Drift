package app.drift.player;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import static app.drift.player.Ui.*;

/** Release history ships with the APK. Opening it never contacts the update feed. */
public final class ChangesActivity extends Activity {
    private Ui u;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        u=new Ui(this);
        LinearLayout page=u.screen();
        ((View)page.getParent()).setId(R.id.release_scroll);
        LinearLayout header=u.row();
        header.addView(u.tool("Back",BACK,v->finish()),u.lp(48,48));
        u.gap(header,6);
        LinearLayout title=u.column();
        title.addView(heading(getString(R.string.whats_changed),25));
        u.gap(title,3);
        title.addView(u.text(getString(R.string.app_name),14,MUTED,false));
        header.addView(title,u.grow());
        header.setMinimumHeight(u.d(58));
        page.addView(header,u.lp(MATCH,WRAP));
        u.gap(page,18);

        ReleaseNote[] notes=Edition.changes();
        LinearLayout current=u.column();
        current.setBackground(u.surface(PANEL,21));
        u.pad(current,18,18);
        LinearLayout version=u.row();
        version.addView(u.text("Version "+BuildConfig.VERSION_NAME,15,ACCENT,true),u.grow());
        u.gap(version,6);
        version.addView(u.icon("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12M7.5 12L10.5 15L16.5 9",ACCENT,16),u.lp(18,18));
        u.gap(version,5);
        version.addView(u.text("Installed",13,ACCENT,true));
        current.addView(version,u.lp(MATCH,WRAP));
        u.gap(current,14);
        addNote(current,notes[0],20);
        page.addView(current,u.lp(MATCH,WRAP));

        u.gap(page,26);
        page.addView(heading("Previous versions",20));
        u.gap(page,4);
        for(int i=1;i<notes.length;i++){
            if(i>1){
                View divider=new View(this);
                divider.setBackgroundColor(LINE);
                page.addView(divider,new LinearLayout.LayoutParams(MATCH,1));
            }
            LinearLayout row=u.row();
            row.setGravity(Gravity.TOP);
            u.pad(row,0,18);
            TextView number=u.text("v"+notes[i].version(),14,ACCENT,true);
            number.setMinWidth(u.d(48));
            number.setPadding(0,u.d(2),0,0);
            row.addView(number);
            u.gap(row,10);
            LinearLayout copy=u.column();
            addNote(copy,notes[i],16);
            row.addView(copy,u.grow());
            page.addView(row,u.lp(MATCH,WRAP));
        }
    }

    private TextView heading(String title,int size){
        TextView text=u.text(title,size,WHITE,true);
        ViewCompat.setAccessibilityHeading(text,true);
        return text;
    }

    private void addNote(LinearLayout column,ReleaseNote note,int size){
        column.addView(heading(note.title(),size));
        u.gap(column,6);
        TextView detail=u.text(note.description(),14,MUTED,false);
        detail.setLineSpacing(0,1.16f);
        column.addView(detail);
    }
}
