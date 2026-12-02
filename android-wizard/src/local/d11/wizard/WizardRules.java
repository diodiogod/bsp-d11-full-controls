package local.d11.wizard;

public final class WizardRules {
 public static boolean decision(boolean prepared,boolean exported,boolean busy,int image,String selected,String backupUnit,String checkedUnit,String plan,String checkedPlan){return prepared&&exported&&!busy&&(image==1||image==2)&&selected!=null&&!selected.isEmpty()&&selected.equals(backupUnit)&&selected.equals(checkedUnit)&&plan!=null&&!plan.isEmpty()&&plan.equals(checkedPlan);}
 private WizardRules(){}
}
