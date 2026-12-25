import { AccessLog } from "@/components/keys/AccessLog";
import { ActiveKeys } from "@/components/keys/ActiveKeys";
import { ApiKeyTable } from "@/components/keys/ApiKeyTable";
import { PageHeader } from "@/components/layout/PageHeader";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";

const panel = "mt-4 space-y-4";

const ApiKeys = () => (
  <>
    <PageHeader
      title="Keys"
      description="Callers sign in with an API key. What is counted and limited is the key they send in each request."
    />
    <Tabs defaultValue="api-keys">
      <TabsList className="h-auto rounded-xl bg-card p-1">
        <TabsTrigger value="api-keys" className="rounded-lg data-[state=active]:bg-accent">API keys</TabsTrigger>
        <TabsTrigger value="active" className="rounded-lg data-[state=active]:bg-accent">Active keys</TabsTrigger>
        <TabsTrigger value="log" className="rounded-lg data-[state=active]:bg-accent">Access log</TabsTrigger>
      </TabsList>
      <TabsContent value="api-keys" className={panel}><ApiKeyTable /></TabsContent>
      <TabsContent value="active" className={panel}><ActiveKeys /></TabsContent>
      <TabsContent value="log" className={panel}><AccessLog /></TabsContent>
    </Tabs>
  </>
);

export default ApiKeys;
